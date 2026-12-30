import io
import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.parse
import urllib.request
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import resolve_inputs as ri


class FakeGitHub:
    def __init__(self):
        self.routes = {}
        self.requests = []
        self.lock = threading.Lock()
        outer = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def do_GET(self):
                with outer.lock:
                    outer.requests.append((self.path, self.headers.get('Authorization', '')))
                route_path = urllib.parse.urlsplit(self.path).path
                route = outer.routes.get(route_path)
                if route is None:
                    self.send_response(404)
                    self.end_headers()
                    return
                status, headers, body = route
                self.send_response(status)
                for key, value in headers.items():
                    self.send_header(key, value)
                self.send_header('Content-Length', str(len(body)))
                self.end_headers()
                self.wfile.write(body)

        self.server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.base = f'http://127.0.0.1:{self.server.server_address[1]}'

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=2)

    def json(self, path, payload, status=200):
        self.routes[path] = (status, {'Content-Type': 'application/json'},
                             json.dumps(payload).encode('utf-8'))

    def raw(self, path, body, status=200, headers=None):
        self.routes[path] = (status, headers or {}, body)


def artifact_zip(files):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, 'w') as archive:
        for name, content in files.items():
            archive.writestr(name, content)
    return buffer.getvalue()


def lock_record(kuayue_sha='a' * 40, lattice_sha='b' * 40, policy='pinned-source', **extra):
    record = {
        'schema': 1,
        'policy': policy,
        'kuayueRepository': 'KuaYueTeam/KuaYue',
        'kuayueRef': 'refs/heads/main',
        'kuayueSha': kuayue_sha,
        'latticeRepository': 'LatticeTeam/Lattice',
        'latticeRef': 'refs/heads/master',
        'latticeSha': lattice_sha,
    }
    record.update(extra)
    return record


class ResolveInputsTests(unittest.TestCase):
    def setUp(self):
        self.github = FakeGitHub()
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)

    def tearDown(self):
        self.github.close()
        self.temp.cleanup()

    def test_load_lattice_lock_valid_and_invalid(self):
        path = self.root / 'lock.json'
        path.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': 'a' * 40, 'ref': 'master'}))
        lock = ri.load_lattice_lock(path)
        self.assertEqual(lock['sha'], 'a' * 40)
        self.assertEqual(lock['ref'], 'master')

        path.write_text(json.dumps({'repository': 'Other/Lattice', 'sha': 'a' * 40}))
        with self.assertRaises(ri.ResolveError):
            ri.load_lattice_lock(path)
        path.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': 'short'}))
        with self.assertRaises(ri.ResolveError):
            ri.load_lattice_lock(path)
        with self.assertRaises(ri.ResolveError):
            ri.load_lattice_lock(self.root / 'missing.json')

    def test_repository_lock_file_is_the_pinned_lattice_commit(self):
        lock = ri.load_lattice_lock(ri.DEFAULT_LOCK_FILE)
        self.assertEqual(lock['repository'], 'LatticeTeam/Lattice')
        self.assertEqual(lock['sha'], 'b6c2a5bee5a5daf77914bf30b4458cdc2d55cd53')
        self.assertEqual(lock['ref'], 'fix/long-carriage-part-picking')

    def test_default_head_resolves_branch_and_sha(self):
        sha = '1' * 40
        self.github.json('/repos/LatticeTeam/Lattice', {'default_branch': 'master'})
        self.github.json('/repos/LatticeTeam/Lattice/git/ref/heads/master',
                         {'object': {'type': 'commit', 'sha': sha}})
        resolved = ri.resolve_default_head(self.github.base, token='secret-token', sleep=lambda _: None)
        self.assertEqual(resolved['latticeRepository'], 'LatticeTeam/Lattice')
        self.assertEqual(resolved['latticeRef'], 'refs/heads/master')
        self.assertEqual(resolved['latticeSha'], sha)
        paths = [entry[0] for entry in self.github.requests]
        self.assertEqual(paths, ['/repos/LatticeTeam/Lattice',
                                 '/repos/LatticeTeam/Lattice/git/ref/heads/master'])
        self.assertTrue(all(entry[1] == 'Bearer secret-token' for entry in self.github.requests))

    def test_default_head_encodes_branch_and_fails_without_fallback(self):
        self.github.json('/repos/LatticeTeam/Lattice', {'default_branch': 'release/2.0'})
        self.github.json('/repos/LatticeTeam/Lattice/git/ref/heads/release/2.0',
                         {'object': {'type': 'commit', 'sha': 'c' * 40}})
        resolved = ri.resolve_default_head(self.github.base, sleep=lambda _: None)
        self.assertEqual(resolved['latticeRef'], 'refs/heads/release/2.0')
        self.assertEqual(resolved['latticeSha'], 'c' * 40)

        self.github.routes.clear()
        with self.assertRaises(ri.ResolveError):
            ri.resolve_default_head(self.github.base, sleep=lambda _: None, retries=2)

    def test_default_head_rejects_invalid_sha_and_ref_type(self):
        self.github.json('/repos/LatticeTeam/Lattice', {'default_branch': 'master'})
        self.github.json('/repos/LatticeTeam/Lattice/git/ref/heads/master',
                         {'object': {'type': 'commit', 'sha': 'not-a-sha'}})
        with self.assertRaises(ri.ResolveError):
            ri.resolve_default_head(self.github.base, sleep=lambda _: None)
        self.github.json('/repos/LatticeTeam/Lattice/git/ref/heads/master',
                         {'object': {'type': 'tag', 'sha': 'd' * 40}})
        with self.assertRaises(ri.ResolveError):
            ri.resolve_default_head(self.github.base, sleep=lambda _: None)

    def test_default_head_refuses_api_redirect(self):
        self.github.raw('/repos/LatticeTeam/Lattice', b'', status=302,
                        headers={'Location': f'{self.github.base}/elsewhere'})
        with self.assertRaises(ri.ResolveError):
            ri.resolve_default_head(self.github.base, token='secret', sleep=lambda _: None, retries=1,
                                    opener=urllib.request.build_opener(ri.NoRedirect()))
        self.assertEqual([path for path, _ in self.github.requests], ['/repos/LatticeTeam/Lattice'])

    def test_diagnostic_lattice_sha_does_not_call_api(self):
        sha = 'e' * 40
        resolved = ri.resolve_default_head('http://127.0.0.1:1', diagnostic_lattice_sha=sha.upper())
        self.assertEqual(resolved['latticeSha'], sha)
        self.assertEqual(resolved['latticeRef'], 'diagnostic-sha')
        self.assertEqual(self.github.requests, [])
        with self.assertRaises(ri.ResolveError):
            ri.resolve_default_head(self.github.base, diagnostic_lattice_sha='invalid')

    def test_maven_policy_validates_and_records_coordinates(self):
        nightly_version = '1.0.0-nightly-20261221-abcdefabcdef'
        resolved = ri.resolve_maven('f' * 40, nightly_version, 'https://maven.kycraft.cn/maven/nightly/')
        self.assertEqual(resolved['latticeMaven']['groupId'], 'cn.kycraft.lattice')
        self.assertEqual(resolved['latticeMaven']['artifactId'], 'lattice')
        self.assertEqual(resolved['latticeMaven']['version'], nightly_version)
        self.assertEqual(resolved['latticeMaven']['repositoryUrl'], 'https://maven.kycraft.cn/maven/nightly/')
        internal = ri.resolve_maven('f' * 40, '1.0.0-internal-20261221-abcdefabcdef',
                                    'https://maven.kycraft.cn/maven/internal/')
        self.assertEqual(internal['latticeMaven']['version'], '1.0.0-internal-20261221-abcdefabcdef')
        with self.assertRaises(ri.ResolveError):
            ri.resolve_maven('bad', '1.0.0', 'https://maven.kycraft.cn/maven/nightly/')
        with self.assertRaises(ri.ResolveError):
            ri.resolve_maven('f' * 40, 'bad version', 'https://maven.kycraft.cn/maven/nightly/')
        with self.assertRaises(ri.ResolveError):
            ri.resolve_maven('f' * 40, '1.0.0-nightly-abcdefabcdef', 'https://maven.kycraft.cn/maven/nightly/')
        with self.assertRaises(ri.ResolveError):
            ri.resolve_maven('f' * 40, '1.0.0-nightly-20260230-abcdefabcdef', 'https://maven.kycraft.cn/maven/nightly/')
        with self.assertRaises(ri.ResolveError):
            ri.resolve_maven('f' * 40, '1.0.0-internal-abcdefabcdef', 'https://maven.kycraft.cn/maven/internal/')
        with self.assertRaises(ri.ResolveError):
            ri.resolve_maven('f' * 40, '1.0.0', 'http://maven.kycraft.cn/maven/nightly/')
        with self.assertRaises(ri.ResolveError):
            ri.resolve_maven('f' * 40, '1.0.0', 'https://user:pass@maven.kycraft.cn/maven/nightly/')

    def test_resolve_pinned_source_writes_record_and_outputs(self):
        lock_file = self.root / 'lattice.lock.json'
        lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': 'a' * 40, 'ref': 'master'}))
        output_file = self.root / 'github_output'
        destination = self.root / 'lock-out'
        with mock.patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}, clear=False):
            record, artifact_id, needs_upload = ri.resolve_inputs(
                destination=destination,
                kuayue_sha='b' * 40,
                policy='pinned-source',
                kuayue_ref='refs/heads/main',
                lock_file=lock_file,
                run_id='',
                restore=False,
                sleep=lambda _: None,
            )
        self.assertIsNone(artifact_id)
        self.assertTrue(needs_upload)
        self.assertEqual(record['policy'], 'pinned-source')
        self.assertEqual(record['latticeSha'], 'a' * 40)
        self.assertEqual(record['kuayueSha'], 'b' * 40)
        written = json.loads((destination / 'source-lock.json').read_text())
        self.assertEqual(written, record)
        outputs = output_file.read_text()
        self.assertIn('needs-upload=true\n', outputs)
        self.assertIn('lattice-sha=' + 'a' * 40 + '\n', outputs)

    def test_resolve_fails_on_invalid_inputs_and_missing_lock(self):
        destination = self.root / 'lock-out'
        with self.assertRaises(ri.ResolveError):
            ri.resolve_inputs(destination=destination, kuayue_sha='bad', policy='pinned-source',
                              lock_file=self.root / 'missing.json', restore=False)
        with self.assertRaises(ri.ResolveError):
            ri.resolve_inputs(destination=destination, kuayue_sha='a' * 40, policy='pinned-source',
                              lock_file=self.root / 'missing.json', restore=False)
        lock_file = self.root / 'lock.json'
        lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': 'a' * 40}))
        with self.assertRaises(ri.ResolveError):
            ri.resolve_inputs(destination=destination, kuayue_sha='a' * 40, policy='unknown',
                              lock_file=lock_file, restore=False)
        with self.assertRaises(ri.ResolveError):
            ri.resolve_inputs(destination=destination, kuayue_sha='a' * 40, policy='maven',
                              lock_file=lock_file, restore=False)

    def test_resolve_default_head_failure_never_falls_back_to_lock(self):
        lock_file = self.root / 'lock.json'
        lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': 'a' * 40}))
        with self.assertRaises(ri.ResolveError):
            ri.resolve_inputs(destination=self.root / 'out', kuayue_sha='b' * 40,
                              policy='default-head', lock_file=lock_file, api_url=self.github.base,
                              restore=False, retries=1, sleep=lambda _: None)
        self.assertFalse((self.root / 'out' / 'source-lock.json').exists())

    def test_restore_existing_lock_skips_api_resolution_and_validates(self):
        kuayue_sha = 'b' * 40
        lattice_sha = 'c' * 40
        existing = lock_record(kuayue_sha=kuayue_sha, lattice_sha=lattice_sha)
        zip_bytes = artifact_zip({'source-lock.json': json.dumps(existing)})
        self.github.json('/repos/KuaYueTeam/KuaYue/actions/runs/555/artifacts',
                         {'total_count': 1, 'artifacts': [
                             {'id': 77, 'name': 'source-lock-555', 'expired': False, 'size_in_bytes': len(zip_bytes)}]})
        self.github.raw('/repos/KuaYueTeam/KuaYue/actions/artifacts/77/zip', zip_bytes)
        # If resolve tried the API for a new lock it would hit this path and fail.
        self.github.raw('/repos/LatticeTeam/Lattice', b'', status=500)
        lock_file = self.root / 'lock.json'
        lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': lattice_sha, 'ref': 'master'}))
        output_file = self.root / 'github_output'
        destination = self.root / 'out'
        with mock.patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}, clear=False):
            record, artifact_id, needs_upload = ri.resolve_inputs(
                destination=destination,
                kuayue_sha=kuayue_sha,
                policy='pinned-source',
                kuayue_ref='refs/heads/main',
                lock_file=lock_file,
                run_id='555',
                api_url=self.github.base,
                token='token',
                restore=True,
                sleep=lambda _: None,
            )
        self.assertEqual(record, existing)
        self.assertEqual(artifact_id, 77)
        self.assertFalse(needs_upload)
        self.assertTrue((destination / 'source-lock.json').is_file())
        outputs = output_file.read_text()
        self.assertIn('needs-upload=false', outputs)
        self.assertIn('existing-artifact-id=77', outputs)
        paths = [path for path, _ in self.github.requests]
        self.assertNotIn('/repos/LatticeTeam/Lattice', paths)

    def test_restore_rejects_artifact_with_wrong_sha_or_policy(self):
        kuayue_sha = 'b' * 40
        cases = [
            lock_record(kuayue_sha='d' * 40, lattice_sha='c' * 40),
            lock_record(kuayue_sha=kuayue_sha, lattice_sha='c' * 40, policy='default-head'),
        ]
        for index, existing in enumerate(cases):
            zip_bytes = artifact_zip({'source-lock.json': json.dumps(existing)})
            self.github.json('/repos/KuaYueTeam/KuaYue/actions/runs/556/artifacts',
                             {'total_count': 1, 'artifacts': [
                                 {'id': 80 + index, 'name': 'source-lock-556', 'expired': False,
                                  'size_in_bytes': len(zip_bytes)}]})
            self.github.raw(f'/repos/KuaYueTeam/KuaYue/actions/artifacts/{80 + index}/zip', zip_bytes)
            lock_file = self.root / f'lock-{index}.json'
            lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': 'c' * 40}))
            with self.assertRaises(ri.ResolveError):
                ri.resolve_inputs(destination=self.root / f'out-{index}', kuayue_sha=kuayue_sha,
                                  policy='pinned-source', kuayue_ref='refs/heads/main',
                                  lock_file=lock_file, run_id='556', api_url=self.github.base,
                                  token='token', restore=True, sleep=lambda _: None)
            self.assertFalse((self.root / f'out-{index}' / 'source-lock.json').exists())

    def test_rerun_without_existing_lock_artifact_fails_instead_of_resolving(self):
        self.github.json('/repos/KuaYueTeam/KuaYue/actions/runs/559/artifacts',
                         {'total_count': 0, 'artifacts': []})
        self.github.json('/repos/LatticeTeam/Lattice', {'default_branch': 'master'})
        lock_file = self.root / 'lock.json'
        lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': 'c' * 40}))
        with mock.patch.dict(os.environ, {'GITHUB_RUN_ATTEMPT': '2'}, clear=False):
            with self.assertRaises(ri.ResolveError):
                ri.resolve_inputs(destination=self.root / 'out', kuayue_sha='b' * 40,
                                  policy='default-head', lock_file=lock_file, run_id='559',
                                  api_url=self.github.base, token='token', restore=True,
                                  sleep=lambda _: None)
        self.assertFalse((self.root / 'out' / 'source-lock.json').exists())
        self.assertEqual([path.split('?')[0] for path, _ in self.github.requests],
                         ['/repos/KuaYueTeam/KuaYue/actions/runs/559/artifacts'])

    def test_rerun_restores_frozen_lock_cache_for_default_head(self):
        kuayue_sha = 'b' * 40
        lattice_sha = 'c' * 40
        existing = lock_record(kuayue_sha=kuayue_sha, lattice_sha=lattice_sha, policy='default-head')
        frozen_lock = self.root / 'ci-lock-cache' / 'source-lock.json'
        frozen_lock.parent.mkdir(parents=True)
        frozen_lock.write_text(json.dumps(existing))
        self.github.json('/repos/KuaYueTeam/KuaYue/actions/runs/560/artifacts',
                         {'total_count': 0, 'artifacts': []})
        # If resolve tried the API for a new default HEAD it would hit this path and fail.
        self.github.raw('/repos/LatticeTeam/Lattice', b'', status=500)
        output_file = self.root / 'github_output'
        destination = self.root / 'out'
        with mock.patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                          'GITHUB_RUN_ATTEMPT': '2'}, clear=False):
            record, artifact_id, needs_upload = ri.resolve_inputs(
                destination=destination,
                kuayue_sha=kuayue_sha,
                policy='default-head',
                kuayue_ref='refs/heads/main',
                run_id='560',
                api_url=self.github.base,
                token='token',
                restore=True,
                frozen_lock=frozen_lock,
                sleep=lambda _: None,
            )
        self.assertEqual(record, existing)
        self.assertIsNone(artifact_id)
        self.assertTrue(needs_upload)
        self.assertEqual(json.loads((destination / 'source-lock.json').read_text()), existing)
        outputs = output_file.read_text()
        self.assertIn('needs-upload=true\n', outputs)
        self.assertIn('lattice-sha=' + lattice_sha + '\n', outputs)
        self.assertIn('kuayue-sha=' + kuayue_sha + '\n', outputs)
        self.assertIn('policy=default-head\n', outputs)
        self.assertNotIn('existing-artifact-id=', outputs)
        paths = [path.split('?')[0] for path, _ in self.github.requests]
        self.assertEqual(paths, ['/repos/KuaYueTeam/KuaYue/actions/runs/560/artifacts'])
        self.assertNotIn('/repos/LatticeTeam/Lattice', paths)

    def test_rerun_restores_frozen_lock_cache_for_pinned_source(self):
        kuayue_sha = 'b' * 40
        lattice_sha = 'c' * 40
        existing = lock_record(kuayue_sha=kuayue_sha, lattice_sha=lattice_sha)
        frozen_lock = self.root / 'ci-lock-cache' / 'source-lock.json'
        frozen_lock.parent.mkdir(parents=True)
        frozen_lock.write_text(json.dumps(existing))
        lock_file = self.root / 'lock.json'
        lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': lattice_sha, 'ref': 'master'}))
        self.github.json('/repos/KuaYueTeam/KuaYue/actions/runs/561/artifacts',
                         {'total_count': 0, 'artifacts': []})
        output_file = self.root / 'github_output'
        destination = self.root / 'out'
        with mock.patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                          'GITHUB_RUN_ATTEMPT': '3'}, clear=False):
            record, artifact_id, needs_upload = ri.resolve_inputs(
                destination=destination,
                kuayue_sha=kuayue_sha,
                policy='pinned-source',
                kuayue_ref='refs/heads/main',
                lock_file=lock_file,
                run_id='561',
                api_url=self.github.base,
                token='token',
                restore=True,
                frozen_lock=frozen_lock,
                sleep=lambda _: None,
            )
        self.assertEqual(record, existing)
        self.assertIsNone(artifact_id)
        self.assertTrue(needs_upload)
        self.assertEqual(json.loads((destination / 'source-lock.json').read_text()), existing)
        outputs = output_file.read_text()
        self.assertIn('needs-upload=true\n', outputs)
        self.assertIn('lattice-sha=' + lattice_sha + '\n', outputs)
        self.assertIn('policy=pinned-source\n', outputs)
        self.assertNotIn('existing-artifact-id=', outputs)
        paths = [path.split('?')[0] for path, _ in self.github.requests]
        self.assertEqual(paths, ['/repos/KuaYueTeam/KuaYue/actions/runs/561/artifacts'])

    def test_rerun_rejects_mismatched_or_invalid_frozen_lock_cache(self):
        kuayue_sha = 'b' * 40
        lattice_sha = 'c' * 40
        lock_file = self.root / 'lock.json'
        lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': lattice_sha, 'ref': 'master'}))
        self.github.json('/repos/KuaYueTeam/KuaYue/actions/runs/562/artifacts',
                         {'total_count': 0, 'artifacts': []})
        cases = [
            lock_record(kuayue_sha=kuayue_sha, lattice_sha='d' * 40),
            lock_record(kuayue_sha='e' * 40, lattice_sha=lattice_sha),
            lock_record(kuayue_sha=kuayue_sha, lattice_sha=lattice_sha, policy='default-head'),
        ]
        for index, existing in enumerate(cases):
            frozen_lock = self.root / f'frozen-{index}.json'
            frozen_lock.write_text(json.dumps(existing))
            destination = self.root / f'out-{index}'
            with mock.patch.dict(os.environ, {'GITHUB_RUN_ATTEMPT': '2'}, clear=False):
                with self.assertRaises(ri.ResolveError):
                    ri.resolve_inputs(destination=destination, kuayue_sha=kuayue_sha,
                                      policy='pinned-source', kuayue_ref='refs/heads/main',
                                      lock_file=lock_file, run_id='562', api_url=self.github.base,
                                      token='token', restore=True, frozen_lock=frozen_lock,
                                      sleep=lambda _: None)
            self.assertFalse((destination / 'source-lock.json').exists())
        invalid_json = self.root / 'frozen-bad.json'
        invalid_json.write_text('{not json')
        destination = self.root / 'out-bad'
        with mock.patch.dict(os.environ, {'GITHUB_RUN_ATTEMPT': '2'}, clear=False):
            with self.assertRaises(ri.ResolveError):
                ri.resolve_inputs(destination=destination, kuayue_sha=kuayue_sha,
                                  policy='pinned-source', kuayue_ref='refs/heads/main',
                                  lock_file=lock_file, run_id='562', api_url=self.github.base,
                                  token='token', restore=True, frozen_lock=invalid_json,
                                  sleep=lambda _: None)
        self.assertFalse((destination / 'source-lock.json').exists())

    def test_rerun_pinned_source_without_cache_resolves_fresh(self):
        kuayue_sha = 'b' * 40
        lattice_sha = 'c' * 40
        lock_file = self.root / 'lock.json'
        lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': lattice_sha, 'ref': 'master'}))
        self.github.json('/repos/KuaYueTeam/KuaYue/actions/runs/563/artifacts',
                         {'total_count': 0, 'artifacts': []})
        output_file = self.root / 'github_output'
        destination = self.root / 'out'
        with mock.patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                          'GITHUB_RUN_ATTEMPT': '2'}, clear=False):
            record, artifact_id, needs_upload = ri.resolve_inputs(
                destination=destination,
                kuayue_sha=kuayue_sha,
                policy='pinned-source',
                kuayue_ref='refs/heads/main',
                lock_file=lock_file,
                run_id='563',
                api_url=self.github.base,
                token='token',
                restore=True,
                frozen_lock=self.root / 'missing-frozen-lock.json',
                sleep=lambda _: None,
            )
        self.assertIsNone(artifact_id)
        self.assertTrue(needs_upload)
        self.assertEqual(record['kuayueSha'], kuayue_sha)
        self.assertEqual(record['latticeSha'], lattice_sha)
        self.assertEqual(record['policy'], 'pinned-source')
        self.assertEqual(json.loads((destination / 'source-lock.json').read_text()), record)
        outputs = output_file.read_text()
        self.assertIn('needs-upload=true\n', outputs)
        self.assertIn('lattice-sha=' + lattice_sha + '\n', outputs)
        paths = [path.split('?')[0] for path, _ in self.github.requests]
        self.assertEqual(paths, ['/repos/KuaYueTeam/KuaYue/actions/runs/563/artifacts'])

    def test_restore_rejects_expired_or_malformed_artifact(self):
        self.github.json('/repos/KuaYueTeam/KuaYue/actions/runs/557/artifacts',
                         {'total_count': 1, 'artifacts': [
                             {'id': 90, 'name': 'source-lock-557', 'expired': True, 'size_in_bytes': 10}]})
        lock_file = self.root / 'lock.json'
        lock_file.write_text(json.dumps({'repository': 'LatticeTeam/Lattice', 'sha': 'c' * 40}))
        with self.assertRaises(ri.ResolveError):
            ri.resolve_inputs(destination=self.root / 'out', kuayue_sha='b' * 40, policy='pinned-source',
                              lock_file=lock_file, run_id='557', api_url=self.github.base,
                              token='token', restore=True, sleep=lambda _: None)
        self.github.json('/repos/KuaYueTeam/KuaYue/actions/runs/558/artifacts',
                         {'total_count': 1, 'artifacts': [
                             {'id': 91, 'name': 'source-lock-558', 'expired': False, 'size_in_bytes': 100}]})
        bad_zip = artifact_zip({'source-lock.json': '{}', 'extra.json': '{}'})
        self.github.raw('/repos/KuaYueTeam/KuaYue/actions/artifacts/91/zip', bad_zip)
        with self.assertRaises(ri.ResolveError):
            ri.resolve_inputs(destination=self.root / 'out2', kuayue_sha='b' * 40, policy='pinned-source',
                              lock_file=lock_file, run_id='558', api_url=self.github.base,
                              token='token', restore=True, sleep=lambda _: None)

    def test_artifact_redirect_strips_authorization_cross_host(self):
        request = urllib.request.Request('https://api.github.com/repos/x/y/actions/artifacts/1/zip',
                                         headers={'Authorization': 'Bearer token'})
        redirected = ri.ArtifactRedirect().redirect_request(
            request, None, 302, 'Found', {}, 'https://pipelines.actions.githubusercontent.com/storage')
        self.assertFalse(redirected.has_header('Authorization'))
        with self.assertRaises(ri.ResolveError):
            ri.ArtifactRedirect().redirect_request(
                request, None, 302, 'Found', {}, 'http://insecure.example/zip')

    def test_cli_returns_nonzero_on_failure(self):
        code = ri.main(['resolve', '--destination', str(self.root / 'out'), '--kuayue-sha', 'bad',
                        '--policy', 'pinned-source', '--lock-file', str(self.root / 'lock.json')])
        self.assertEqual(code, 1)


if __name__ == '__main__':
    unittest.main()
