import base64
import hashlib
import io
import json
import os
import sys
import tempfile
import threading
import unittest
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gradle_retry as gr
import maven_nightly as mn

GROUP = 'cn.kycraft.kuayue'
ARTIFACT = 'kuayue'
KUAYUE_SHA = 'a' * 40
LATTICE_SHA = 'b' * 40
BUILD_DATE = '20261221'
LATTICE_NIGHTLY_VERSION = f'1.0.0-nightly-{BUILD_DATE}-abcdefabcdef'
VERSION = f'2.0.0-nightly-{BUILD_DATE}-{KUAYUE_SHA[:12]}'


def make_pom(version=VERSION, kuayue_sha=KUAYUE_SHA, lattice_sha=LATTICE_SHA, lattice_version=None, overrides=None):
    properties = {
        'kuayue.channel': 'nightly',
        'kuayue.baseVersion': '2.0.0',
        'kuayue.repository': 'nightly',
        'kuayue.buildId': kuayue_sha,
        'kuayue.sourceSha': kuayue_sha,
        'kuayue.lattice.sourceSha': lattice_sha,
    }
    if lattice_version:
        properties['kuayue.lattice.version'] = lattice_version
    if overrides:
        properties.update(overrides)
    props_xml = '\n'.join(f'    <{key}>{value}</{key}>' for key, value in properties.items())
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<project xmlns="http://maven.apache.org/POM/4.0.0">\n'
        '  <modelVersion>4.0.0</modelVersion>\n'
        f'  <groupId>{GROUP}</groupId>\n'
        f'  <artifactId>{ARTIFACT}</artifactId>\n'
        f'  <version>{version}</version>\n'
        '  <packaging>jar</packaging>\n'
        '  <properties>\n'
        f'{props_xml}\n'
        '  </properties>\n'
        '</project>\n'
    ).encode('utf-8')


def make_jar(version=VERSION, extra=None):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, 'w', zipfile.ZIP_DEFLATED) as archive:
        archive.writestr('META-INF/MANIFEST.MF',
                         f'Manifest-Version: 1.0\nKuaYue-Channel: nightly\nKuaYue-Publication-Version: {version}\n')
        archive.writestr('cn/kycraft/kuayue/KuaYue.class', b'placeholder-class')
        if extra:
            archive.writestr('extra/conflict.txt', extra)
    return buffer.getvalue()


def make_metadata(version=VERSION, versions=None, extra_versions=None):
    entries = list(extra_versions or [])
    target = version if versions is None else versions
    if target not in entries:
        entries.append(target)
    version_xml = '\n'.join(f'      <version>{entry}</version>' for entry in entries)
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<metadata>\n'
        f'  <groupId>{GROUP}</groupId>\n'
        f'  <artifactId>{ARTIFACT}</artifactId>\n'
        '  <versioning>\n'
        f'    <latest>{target}</latest>\n'
        '    <versions>\n'
        f'{version_xml}\n'
        '    </versions>\n'
        '  </versioning>\n'
        '</metadata>\n'
    ).encode('utf-8')


def build_bundle(root, *, version=VERSION, kuayue_sha=KUAYUE_SHA, lattice_sha=LATTICE_SHA,
                 policy='pinned-source', lattice_version=None, pom_overrides=None,
                 jar_extra=None, with_module=False, metadata_bytes=None, runtime_mods=None,
                 lattice_maven=None):
    bundle = Path(root) / 'bundle'
    if bundle.exists():
        import shutil
        shutil.rmtree(bundle)
    artifact_dir = bundle / 'maven/cn/kycraft/kuayue/kuayue' / version
    artifact_dir.mkdir(parents=True)
    files = {
        f'maven/cn/kycraft/kuayue/kuayue/{version}/kuayue-{version}.pom':
            make_pom(version, kuayue_sha, lattice_sha, lattice_version, pom_overrides),
        f'maven/cn/kycraft/kuayue/kuayue/{version}/kuayue-{version}.jar':
            make_jar(version, jar_extra),
        'maven/cn/kycraft/kuayue/kuayue/maven-metadata.xml':
            metadata_bytes if metadata_bytes is not None else make_metadata(version),
    }
    if with_module:
        files[f'maven/cn/kycraft/kuayue/kuayue/{version}/kuayue-{version}.module'] = b'{"formatVersion":"1.1"}\n'
    runtime_mods = runtime_mods or {'lattice-1.0.0.jar': b'runtime-mod-bytes'}
    for name, content in runtime_mods.items():
        files[f'runtime-mods/{name}'] = content
    for relative, content in files.items():
        path = bundle / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(content)
    manifest = {
        'schema': 1,
        'groupId': GROUP,
        'artifactId': ARTIFACT,
        'version': version,
        'repository': 'nightly',
        'policy': policy,
        'kuayueRepository': 'KuaYueTeam/KuaYue',
        'kuayueRef': 'refs/heads/main',
        'kuayueSha': kuayue_sha,
        'latticeRepository': 'LatticeTeam/Lattice',
        'latticeRef': 'refs/heads/master',
        'latticeSha': lattice_sha,
        'files': {relative: {'size': len(content), 'sha256': hashlib.sha256(content).hexdigest()}
                  for relative, content in files.items()},
        'runtimeMods': [
            {'name': name, 'size': len(content), 'sha256': hashlib.sha256(content).hexdigest()}
            for name, content in runtime_mods.items()
        ],
    }
    if lattice_version:
        manifest['latticeVersion'] = lattice_version
    if policy == 'maven':
        manifest['latticeMaven'] = lattice_maven or {
            'groupId': 'cn.kycraft.lattice', 'artifactId': 'lattice',
            'version': lattice_version or LATTICE_NIGHTLY_VERSION,
            'repositoryUrl': 'https://maven.kycraft.cn/maven/nightly/',
        }
    manifest_bytes = (json.dumps(manifest, sort_keys=True, indent=2) + '\n').encode('utf-8')
    (bundle / 'manifest.json').write_bytes(manifest_bytes)
    checks = ['build', 'checkFeatureBoundaries', 'integrationTest', 'publishedJarCheck', 'localStagingFixture']
    verification = {
        'schema': 1,
        'success': True,
        'groupId': GROUP,
        'artifactId': ARTIFACT,
        'version': version,
        'policy': policy,
        'repository': 'nightly',
        'kuayueSha': kuayue_sha,
        'latticeSha': lattice_sha,
        'bundleManifestSha256': hashlib.sha256(manifest_bytes).hexdigest(),
        'checks': checks,
    }
    (bundle / 'verification.json').write_text(json.dumps(verification, sort_keys=True, indent=2) + '\n')
    return bundle, manifest, files


class FakeMavenServer:
    PREFIX = '/maven/nightly/'

    def __init__(self, generate_checksums=True):
        self.store = {}
        self.get_sequences = {}
        self.put_sequences = {}
        self.redirects = {}
        self.requests = []
        self.puts = []
        self.generate_checksums = generate_checksums
        self.lock = threading.Lock()
        outer = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def _relative(self):
                if not self.path.startswith(outer.PREFIX):
                    return None
                return self.path[len(outer.PREFIX):]

            def _send(self, status, body=b'', headers=None):
                self.send_response(status)
                for key, value in (headers or {}).items():
                    self.send_header(key, value)
                self.send_header('Content-Length', str(len(body)))
                self.end_headers()
                if body:
                    self.wfile.write(body)

            def do_GET(self):
                relative = self._relative()
                with outer.lock:
                    outer.requests.append({
                        'method': 'GET', 'path': self.path, 'relative': relative,
                        'authorization': self.headers.get('Authorization'),
                    })
                    if relative in outer.redirects:
                        self._send(302, headers={'Location': outer.redirects[relative]})
                        return
                    sequence = outer.get_sequences.get(relative)
                    if sequence:
                        action = sequence.pop(0)
                        status = action if isinstance(action, int) else action[0]
                        body = b'' if isinstance(action, int) else action[1]
                        self._send(status, body)
                        return
                    if relative in outer.store:
                        self._send(200, outer.store[relative])
                    else:
                        self._send(404)

            def do_PUT(self):
                length = int(self.headers.get('Content-Length', '0'))
                body = self.rfile.read(length)
                relative = self._relative()
                with outer.lock:
                    outer.requests.append({
                        'method': 'PUT', 'path': self.path, 'relative': relative,
                        'authorization': self.headers.get('Authorization'),
                        'generate_checksums': self.headers.get('X-Generate-Checksums'),
                    })
                    outer.puts.append({'path': relative, 'size': len(body)})
                    if relative in outer.redirects:
                        self._send(302, headers={'Location': outer.redirects[relative]})
                        return
                    sequence = outer.put_sequences.get(relative)
                    if sequence:
                        action = sequence.pop(0)
                        if isinstance(action, int):
                            status, store_it = action, False
                        else:
                            status, store_it = action
                        if store_it:
                            outer._store(relative, body, self.headers.get('X-Generate-Checksums'))
                        self._send(status)
                        return
                    outer._store(relative, body, self.headers.get('X-Generate-Checksums'))
                    self._send(200)

        self.server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.base = f'http://127.0.0.1:{self.server.server_address[1]}{self.PREFIX}'

    def _store(self, relative, body, checksums_header):
        self.store[relative] = body
        if str(checksums_header).lower() == 'true' and self.generate_checksums:
            for algorithm in ('md5', 'sha1', 'sha256'):
                self.store[f'{relative}.{algorithm}'] = hashlib.new(algorithm, body).hexdigest().encode('ascii')

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=2)


class MavenNightlyTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.server = FakeMavenServer()
        self.receipt = self.root / 'receipt.json'

    def tearDown(self):
        self.server.close()
        self.temp.cleanup()

    def publish(self, bundle, **kwargs):
        return mn.publish(
            bundle, self.server.base, self.receipt,
            allowed_base=self.server.base,
            username=kwargs.pop('username', 'build-user'),
            password=kwargs.pop('password', 'build-password'),
            backoff=0,
            sleep=lambda _: None,
            now=kwargs.pop('now', None),
            **kwargs,
        )

    def test_repository_url_validation_restricts_destination(self):
        self.assertEqual(mn.normalize_repository_url('https://maven.kycraft.cn/maven/nightly', mn.ALLOWED_NIGHTLY_BASE),
                         mn.ALLOWED_NIGHTLY_BASE)
        self.assertEqual(mn.normalize_repository_url(self.server.base, self.server.base), self.server.base)
        bad_urls = [
            'https://maven.kycraft.cn/maven/snapshots/',
            'https://evil.example/maven/nightly/',
            'http://maven.kycraft.cn/maven/nightly/',
            'https://user:pass@maven.kycraft.cn/maven/nightly/',
            'https://maven.kycraft.cn/maven/nightly/?x=1',
            'https://maven.kycraft.cn/maven/nightly/#frag',
            'https://maven.kycraft.cn/maven/nightly/../releases/',
            '',
        ]
        for url in bad_urls:
            with self.assertRaises(mn.PublicationError, msg=url):
                mn.normalize_repository_url(url, mn.ALLOWED_NIGHTLY_BASE)

    def test_redirect_refused_and_no_cross_host_request(self):
        other = FakeMavenServer()
        try:
            bundle, _, files = build_bundle(self.root)
            key = 'cn/kycraft/kuayue/kuayue/' + VERSION + f'/kuayue-{VERSION}.pom'
            self.server.redirects[key] = other.base + key
            with self.assertRaises(mn.PublicationError) as context:
                self.publish(bundle)
            self.assertIn('redirect', str(context.exception).lower())
            self.assertEqual(other.requests, [])
            self.assertEqual(self.server.puts, [])
            receipt = json.loads(self.receipt.read_text())
            self.assertEqual(receipt['status'], 'failed-preflight')
            self.assertNotIn('build-password', self.receipt.read_text())
        finally:
            other.close()

    def test_publish_tags_checksums_reuses_and_idempotent(self):
        bundle, manifest, files = build_bundle(self.root, with_module=True)
        output_file = self.root / 'output'
        with mock.patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}, clear=False):
            receipt = self.publish(bundle)
        self.assertEqual(receipt['status'], 'published')
        self.assertIn('status=published\n', output_file.read_text())
        pom_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom'
        jar_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.jar'
        module_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.module'
        metadata_key = 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
        self.assertIn(pom_key, self.server.store)
        self.assertIn(jar_key, self.server.store)
        self.assertIn(module_key, self.server.store)
        self.assertIn(metadata_key, self.server.store)
        self.assertEqual(self.server.store[jar_key], files[f'maven/{jar_key}'])
        self.assertIn(pom_key + '.sha256', self.server.store)
        self.assertTrue(any(r.get('generate_checksums') == 'true' for r in self.server.requests if r['method'] == 'PUT'))
        self.assertEqual(receipt['files'][f'maven/{pom_key}']['action'], 'uploaded')
        self.assertEqual(receipt['metadata']['action'], 'uploaded')
        self.assertEqual(receipt['version'], VERSION)
        self.assertEqual(receipt['repository'], 'nightly')
        self.assertNotIn('build-password', json.dumps(receipt))
        # Same bundle again: no writes at all.
        puts_before = len(self.server.puts)
        receipt_again = self.publish(bundle)
        self.assertEqual(receipt_again['status'], 'reused')
        self.assertEqual(len(self.server.puts), puts_before)
        self.assertTrue(all(item['action'] == 'reused' for item in receipt_again['files'].values()))
        self.assertEqual(receipt_again['metadata']['action'], 'reused')

    def test_partial_write_receipt_and_rerun_completes(self):
        bundle, manifest, files = build_bundle(self.root)
        jar_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.jar'
        pom_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom'
        metadata_key = 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
        self.server.put_sequences[jar_key] = [403]
        with self.assertRaises(mn.PublicationError):
            self.publish(bundle)
        receipt = json.loads(self.receipt.read_text())
        self.assertEqual(receipt['status'], 'failed-partial')
        self.assertEqual(receipt['files'][f'maven/{pom_key}']['action'], 'uploaded')
        self.assertEqual(receipt['files'][f'maven/{jar_key}']['action'], 'failed')
        self.assertEqual(receipt['bundleManifestSha256'],
                         hashlib.sha256((bundle / 'manifest.json').read_bytes()).hexdigest())
        self.assertIn(pom_key, self.server.store)
        self.assertNotIn(jar_key, self.server.store)
        # 401/403 are not retried.
        self.assertEqual([p['path'] for p in self.server.puts].count(jar_key), 1)
        # Rerun with the same bundle recovers missing files without overwriting POM.
        receipt2 = self.publish(bundle)
        self.assertEqual(receipt2['status'], 'published')
        self.assertEqual(receipt2['files'][f'maven/{pom_key}']['action'], 'reused')
        self.assertEqual(receipt2['files'][f'maven/{jar_key}']['action'], 'uploaded')
        self.assertIn(jar_key, self.server.store)
        self.assertIn(metadata_key, self.server.store)

    def test_timeout_after_store_and_transient_retries(self):
        bundle, _, _ = build_bundle(self.root)
        pom_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom'
        jar_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.jar'
        # First PUT writes then reports a gateway timeout; client verifies by GET and succeeds.
        self.server.put_sequences[pom_key] = [(504, True)]
        # JAR gets two retryable 503 responses before succeeding on the third attempt.
        self.server.put_sequences[jar_key] = [(503, False), (503, False)]
        receipt = self.publish(bundle, retries=3)
        self.assertEqual(receipt['status'], 'published')
        self.assertEqual(receipt['files'][f'maven/{pom_key}']['action'], 'uploaded')
        self.assertEqual(receipt['files'][f'maven/{jar_key}']['action'], 'uploaded')
        self.assertEqual(self.server.store[pom_key], build_bundle.__globals__['make_pom']())

    def test_401_fails_without_retry(self):
        bundle, _, _ = build_bundle(self.root)
        pom_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom'
        self.server.put_sequences[pom_key] = [401]
        with self.assertRaises(mn.PublicationError):
            self.publish(bundle, retries=3)
        self.assertEqual([p['path'] for p in self.server.puts].count(pom_key), 1)
        self.assertNotIn(pom_key, self.server.store)
        receipt = json.loads(self.receipt.read_text())
        self.assertEqual(receipt['status'], 'failed-partial')

    def test_conflict_same_source_shas_different_bytes_is_reproducibility_failure(self):
        bundle, manifest, files = build_bundle(self.root)
        pom_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom'
        jar_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.jar'
        metadata_key = 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
        # Existing files have the same source POM bytes, but different JAR bytes.
        self.server._store(pom_key, files[f'maven/{pom_key}'], 'false')
        self.server._store(jar_key, files[f'maven/{jar_key}'] + b' drifted', 'false')
        self.server._store(metadata_key, files[f'maven/{metadata_key}'], 'false')
        before = dict(self.server.store)
        with self.assertRaises(mn.PublicationError) as context:
            self.publish(bundle)
        self.assertIn('Reproducibility conflict', str(context.exception))
        self.assertEqual(self.server.store, before)
        self.assertEqual(self.server.puts, [])
        receipt = json.loads(self.receipt.read_text())
        self.assertEqual(receipt['status'], 'failed-preflight')

    def test_existing_coordinate_with_other_lattice_is_preserved(self):
        bundle, manifest, files = build_bundle(self.root)
        pom_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom'
        jar_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.jar'
        metadata_key = 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
        old_lattice = 'c' * 40
        old_pom = make_pom(VERSION, KUAYUE_SHA, old_lattice)
        old_jar = make_jar(VERSION, extra=b'old-lattice-build')
        self.server._store(pom_key, old_pom, 'false')
        self.server._store(jar_key, old_jar, 'false')
        self.server._store(metadata_key, make_metadata(VERSION), 'false')
        before = dict(self.server.store)
        output_file = self.root / 'output'
        with mock.patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}, clear=False):
            receipt = self.publish(bundle)
        self.assertEqual(receipt['status'], 'already-published-other-lattice')
        self.assertEqual(self.server.store, before)
        self.assertEqual(self.server.puts, [])
        self.assertEqual(receipt['existingCoordinate']['latticeSha'], old_lattice)
        self.assertEqual(receipt['existingCoordinate']['kuayueSha'], KUAYUE_SHA)
        self.assertIn('status=already-published-other-lattice\n', output_file.read_text())
        self.assertNotIn('build-password', json.dumps(receipt))

    def test_invalid_existing_metadata_fails_preflight_without_writes(self):
        bundle, manifest, files = build_bundle(self.root)
        metadata_key = 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
        self.server._store(metadata_key, b'<metadata><broken', 'false')
        before = dict(self.server.store)
        with self.assertRaises(mn.PublicationError):
            self.publish(bundle)
        self.assertEqual(self.server.store, before)
        self.assertEqual(self.server.puts, [])
        self.assertEqual(json.loads(self.receipt.read_text())['status'], 'failed-preflight')

    def test_existing_incomplete_coordinate_fails_without_overwrite(self):
        bundle, manifest, files = build_bundle(self.root)
        pom_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom'
        jar_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.jar'
        metadata_key = 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
        old_pom = make_pom(VERSION, KUAYUE_SHA, 'c' * 40)
        old_jar = make_jar(VERSION, extra=b'old')
        self.server._store(pom_key, old_pom, 'false')
        self.server._store(jar_key, old_jar, 'false')
        # Metadata does not list the version: incomplete coordinate.
        self.server._store(metadata_key, make_metadata('2.0.0-nightly-20261220-ffffffffffff'), 'false')
        before = dict(self.server.store)
        with self.assertRaises(mn.PublicationError):
            self.publish(bundle)
        self.assertEqual(self.server.store, before)
        self.assertEqual(self.server.puts, [])

    def test_conflict_without_existing_pom_provenance_fails(self):
        bundle, manifest, files = build_bundle(self.root)
        jar_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.jar'
        self.server._store(jar_key, b'unknown-jar-bytes', 'false')
        before = dict(self.server.store)
        with self.assertRaises(mn.PublicationError):
            self.publish(bundle)
        self.assertEqual(self.server.store, before)
        self.assertEqual(self.server.puts, [])

    def test_metadata_merge_preserves_history_and_release(self):
        existing = (
            '<?xml version="1.0" encoding="UTF-8"?>\n'
            '<metadata><groupId>cn.kycraft.kuayue</groupId><artifactId>kuayue</artifactId>'
            '<versioning><latest>2.0.0-nightly-20261220-111111111111</latest>'
            '<release>2.0.0-beta.1</release>'
            '<versions><version>2.0.0-beta.1</version>'
            '<version>2.0.0-nightly-20261220-111111111111</version></versions>'
            '<lastUpdated>20260101000000</lastUpdated></versioning></metadata>'
        ).encode()
        template = make_metadata(VERSION)
        merged = mn.merge_metadata(existing, template, now=mn.datetime(2026, 12, 21, 2, 45, tzinfo=mn.timezone.utc))
        root = mn.ET.fromstring(merged)
        versioning = mn._child(root, 'versioning')
        versions = [(n.text or '') for n in mn._children(mn._child(versioning, 'versions'), 'version')]
        self.assertEqual(versions, ['2.0.0-beta.1', '2.0.0-nightly-20261220-111111111111', VERSION])
        self.assertEqual((mn._child(versioning, 'release').text or ''), '2.0.0-beta.1')
        self.assertEqual((mn._child(versioning, 'lastUpdated').text or ''), '20261221024500')
        # If the version already exists, existing bytes are preserved untouched.
        self.assertEqual(mn.merge_metadata(merged, template), merged)

    def test_metadata_merge_nightly_latest_follows_publication_order(self):
        old = '2.0.0-nightly-20261220-b4c6084c1474'
        new = '2.0.0-nightly-20261221-6559a161be72'
        merged = mn.merge_metadata(
            make_metadata(old), make_metadata(new),
            now=mn.datetime(2026, 12, 21, 3, 29, tzinfo=mn.timezone.utc))
        root = mn.ET.fromstring(merged)
        versioning = mn._child(root, 'versioning')
        self.assertEqual((mn._child(versioning, 'latest').text or ''), new)
        versions = [(n.text or '') for n in mn._children(mn._child(versioning, 'versions'), 'version')]
        self.assertEqual(versions, [old, new])
        self.assertEqual((mn._child(versioning, 'lastUpdated').text or ''), '20261221032900')
        # Republishing the already-present older version keeps latest at new.
        replayed = mn.merge_metadata(merged, make_metadata(old))
        self.assertEqual(replayed, merged)
        replayed_versioning = mn._child(mn.ET.fromstring(replayed), 'versioning')
        self.assertEqual((mn._child(replayed_versioning, 'latest').text or ''), new)
        # Republishing the same version is idempotent.
        self.assertEqual(mn.merge_metadata(merged, make_metadata(new)), merged)

    def test_publish_newer_nightly_publication_updates_latest_despite_sha_order(self):
        old_sha = 'b4c6084c1474' + '0' * 28
        new_sha = '6559a161be72' + '0' * 28
        old_version = f'2.0.0-nightly-20261220-{old_sha[:12]}'
        new_version = f'2.0.0-nightly-20261221-{new_sha[:12]}'
        metadata_key = 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
        self.server._store(metadata_key, make_metadata(old_version), 'false')
        bundle, _, _ = build_bundle(self.root, version=new_version, kuayue_sha=new_sha)
        receipt = self.publish(bundle, now=mn.datetime(2026, 12, 21, 3, 29, tzinfo=mn.timezone.utc))
        self.assertEqual(receipt['status'], 'published')
        root = mn.ET.fromstring(self.server.store[metadata_key])
        versioning = mn._child(root, 'versioning')
        self.assertEqual((mn._child(versioning, 'latest').text or ''), new_version)
        self.assertEqual((mn._child(versioning, 'lastUpdated').text or ''), '20261221032900')

    def test_publish_merges_metadata_and_keeps_prior_versions(self):
        bundle, _, _ = build_bundle(self.root)
        metadata_key = 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
        old_version = '2.0.0-nightly-20261220-111111111111'
        self.server._store(metadata_key, make_metadata(old_version), 'false')
        receipt = self.publish(bundle)
        self.assertEqual(receipt['status'], 'published')
        payload = self.server.store[metadata_key].decode()
        self.assertIn(old_version, payload)
        self.assertIn(VERSION, payload)

    def test_publish_rejects_bad_url_lock_and_missing_credentials_without_network(self):
        bundle, manifest, _ = build_bundle(self.root)
        with self.assertRaises(mn.PublicationError):
            mn.publish(bundle, 'https://maven.kycraft.cn/maven/snapshots/', self.receipt,
                       username='user', password='pass', backoff=0, sleep=lambda _: None)
        self.assertEqual(self.server.requests, [])
        self.assertTrue(json.loads(self.receipt.read_text())['status'] == 'failed-preflight')

        self.receipt.unlink()
        lock = self.root / 'lock.json'
        lock.write_text(json.dumps({
            'schema': 1, 'policy': 'pinned-source', 'kuayueRepository': 'KuaYueTeam/KuaYue',
            'kuayueRef': 'refs/heads/main', 'kuayueSha': KUAYUE_SHA,
            'latticeRepository': 'LatticeTeam/Lattice', 'latticeRef': 'refs/heads/master',
            'latticeSha': 'd' * 40,
        }))
        with self.assertRaises(mn.PublicationError):
            self.publish(bundle, lock_path=lock)
        self.assertEqual(self.server.requests, [])
        self.assertEqual(json.loads(self.receipt.read_text())['status'], 'failed-preflight')

        self.receipt.unlink()
        with self.assertRaises(mn.PublicationError):
            self.publish(bundle, username='', password='')
        self.assertEqual(self.server.requests, [])
        self.assertNotIn('build-password', self.receipt.read_text())

    def test_bundle_validation_rejects_tampering_and_inconsistent_metadata(self):
        bundle, manifest, files = build_bundle(self.root)
        jar_path = next((bundle / 'runtime-mods').glob('*.jar'))
        jar_path.write_bytes(b'tampered')
        with self.assertRaises(mn.PublicationError):
            mn.load_bundle(bundle)
        bundle2, _, _ = build_bundle(self.root / 'second')
        verification_path = bundle2 / 'verification.json'
        verification = json.loads(verification_path.read_text())
        verification['success'] = False
        verification_path.write_text(json.dumps(verification))
        with self.assertRaises(mn.PublicationError):
            mn.load_bundle(bundle2)
        bundle3, _, _ = build_bundle(self.root / 'third', pom_overrides={'kuayue.lattice.sourceSha': 'e' * 40})
        with self.assertRaises(mn.PublicationError):
            mn.load_bundle(bundle3)
        bundle4, _, _ = build_bundle(self.root / 'fourth', metadata_bytes=make_metadata('2.0.0-nightly-20261220-ffffffffffff'))
        with self.assertRaises(mn.PublicationError):
            mn.load_bundle(bundle4)
        bundle5, _, _ = build_bundle(self.root / 'fifth')
        manifest_path = bundle5 / 'manifest.json'
        manifest5 = json.loads(manifest_path.read_text())
        manifest5['files']['../escape.txt'] = {'size': 1, 'sha256': '0' * 64}
        manifest_path.write_text(json.dumps(manifest5))
        with self.assertRaises(mn.PublicationError):
            mn.load_bundle(bundle5)

    def test_verify_public_success_and_no_credentials(self):
        bundle, manifest, files = build_bundle(self.root)
        receipt = self.publish(bundle)
        # Public verification uses no Authorization header and checks checksums.
        auth_before = len(self.server.requests)
        fixture_calls = []

        def fake_fixture(root, fixture_dir, repository_url, version, runtime_mods_dir, gradle_user_home):
            fixture_calls.append((root, fixture_dir, repository_url, version, runtime_mods_dir, gradle_user_home))
            return {'exitCode': 0, 'command': ['gradle'], 'stdoutTail': '', 'stderrTail': ''}

        evidence_path = self.root / 'public-verification.json'
        evidence = mn.verify_public(
            bundle, self.server.base, self.receipt,
            allowed_base=self.server.base,
            fixture_runner=fake_fixture,
            root=self.root,
            gradle_user_home=self.root / 'gradle-home',
            destination=evidence_path,
            sleep=lambda _: None, backoff=0,
        )
        self.assertTrue(evidence['success'])
        self.assertEqual(evidence['status'], 'verified')
        self.assertEqual(fixture_calls[0][2], self.server.base)
        self.assertEqual(fixture_calls[0][3], VERSION)
        self.assertEqual(evidence_path.exists(), True)
        for request in self.server.requests[auth_before:]:
            self.assertIsNone(request['authorization'])
        pom_entry = evidence['checksums'][f'maven/cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom']
        self.assertIn('sha256', pom_entry)
        self.assertEqual(pom_entry['sha256'], hashlib.sha256(files[f'maven/cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom']).hexdigest())

    def test_verify_public_retries_transient_404_and_fails_on_missing_or_bad_checksum(self):
        bundle, manifest, files = build_bundle(self.root)
        self.publish(bundle)
        jar_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.jar'
        self.server.get_sequences[jar_key] = [404, 404]

        def fake_fixture(*args, **kwargs):
            return {'exitCode': 0, 'command': ['gradle']}

        evidence = mn.verify_public(
            bundle, self.server.base, self.receipt,
            allowed_base=self.server.base, fixture_runner=fake_fixture,
            root=self.root, gradle_user_home=self.root / 'gradle-home',
            sleep=lambda _: None, backoff=0,
        )
        self.assertTrue(evidence['success'])
        self.assertEqual(self.server.get_sequences[jar_key], [])

        # Wrong checksum sidecar fails.
        checksum_key = f'cn/kycraft/kuayue/kuayue/{VERSION}/kuayue-{VERSION}.pom.sha256'
        original = self.server.store[checksum_key]
        self.server.store[checksum_key] = b'0' * 64
        evidence_path = self.root / 'failed-evidence.json'
        with self.assertRaises(mn.PublicationError):
            mn.verify_public(
                bundle, self.server.base, self.receipt,
                allowed_base=self.server.base, fixture_runner=fake_fixture,
                root=self.root, gradle_user_home=self.root / 'gradle-home',
                destination=evidence_path, sleep=lambda _: None, backoff=0,
            )
        self.assertEqual(json.loads(evidence_path.read_text())['success'], False)
        self.server.store[checksum_key] = original

        # Missing public file fails after bounded retries.
        self.server.store.pop(jar_key)
        with self.assertRaises(mn.PublicationError):
            mn.verify_public(
                bundle, self.server.base, self.receipt,
                allowed_base=self.server.base, fixture_runner=fake_fixture,
                root=self.root, gradle_user_home=self.root / 'gradle-home',
                sleep=lambda _: None, backoff=0,
            )

    def test_verify_public_requires_all_checksum_presence_and_fixture_success(self):
        self.server.generate_checksums = False
        bundle, _, _ = build_bundle(self.root)
        self.publish(bundle)
        with self.assertRaises(mn.PublicationError):
            mn.verify_public(
                bundle, self.server.base, self.receipt,
                allowed_base=self.server.base,
                fixture_runner=lambda *args, **kwargs: {'exitCode': 0},
                root=self.root, gradle_user_home=self.root / 'gradle-home',
                sleep=lambda _: None, backoff=0,
            )
        self.server.generate_checksums = True
        self.server.store.clear()
        self.server.puts.clear()
        bundle2, _, _ = build_bundle(self.root / 'two')
        self.publish(bundle2)
        evidence_path = self.root / 'fixture-fail.json'
        with self.assertRaises(mn.PublicationError):
            mn.verify_public(
                bundle2, self.server.base, self.receipt,
                allowed_base=self.server.base,
                fixture_runner=lambda *args, **kwargs: {'exitCode': 1, 'stderrTail': 'boom'},
                root=self.root, gradle_user_home=self.root / 'gradle-home',
                destination=evidence_path, sleep=lambda _: None, backoff=0,
            )
        evidence = json.loads(evidence_path.read_text())
        self.assertFalse(evidence['success'])
        self.assertEqual(evidence['fixture']['exitCode'], 1)

    def test_verify_public_rejects_incomplete_receipt_and_credentialed_client(self):
        bundle, _, _ = build_bundle(self.root)
        receipt = self.publish(bundle)
        receipt['status'] = 'failed-partial'
        self.receipt.write_text(json.dumps(receipt))
        with self.assertRaises(mn.PublicationError):
            mn.verify_public(bundle, self.server.base, self.receipt,
                             allowed_base=self.server.base,
                             fixture_runner=lambda *a, **k: {'exitCode': 0},
                             root=self.root, gradle_user_home=self.root / 'g',
                             sleep=lambda _: None, backoff=0)
        receipt['status'] = 'published'
        self.receipt.write_text(json.dumps(receipt))
        client = mn.RepositoryClient(self.server.base, 'user', 'pass', allowed_base=self.server.base)
        with self.assertRaises(mn.PublicationError):
            mn.verify_public(bundle, self.server.base, self.receipt,
                             allowed_base=self.server.base, client=client,
                             fixture_runner=lambda *a, **k: {'exitCode': 0},
                             root=self.root, gradle_user_home=self.root / 'g',
                             sleep=lambda _: None, backoff=0)

    def test_maven_policy_bundle_validates_lattice_version(self):
        bundle, manifest, _ = build_bundle(
            self.root, policy='maven', lattice_version=LATTICE_NIGHTLY_VERSION)
        loaded = mn.load_bundle(bundle)
        self.assertEqual(loaded['manifest']['latticeMaven']['version'], LATTICE_NIGHTLY_VERSION)
        bundle_bad, _, _ = build_bundle(
            self.root / 'bad', policy='maven', lattice_version=LATTICE_NIGHTLY_VERSION,
            pom_overrides={'kuayue.lattice.version': '9.9.9'})
        with self.assertRaises(mn.PublicationError):
            mn.load_bundle(bundle_bad)




    def test_version_format_requires_valid_utc_build_date(self):
        self.assertTrue(mn.is_nightly_version(VERSION))
        self.assertTrue(mn.is_nightly_version(f'2.0.0-nightly-{BUILD_DATE}-abcdefabcdef'))
        self.assertEqual(mn.validate_build_date(BUILD_DATE), BUILD_DATE)
        for invalid_date in ('2026121', '202612210', '20261301', '20260230', '20261221x'):
            with self.assertRaises(mn.PublicationError, msg=invalid_date):
                mn.validate_build_date(invalid_date)
        for invalid in (
            f'2.0.0-nightly-{KUAYUE_SHA[:12]}',
            '2.0.0-nightly-local',
            '2.0.0-nightly-20261221-ABCDEFABCDEF',
            '2.0.0-nightly-20261221-abcdefabcde',
            '2.0.0-nightly-20261221-abcdefabcdef0',
            '2.0.0-nightly-20261301-abcdefabcdef',
            '2.0.0-nightly-20260230-abcdefabcdef',
            '2.0.0-internal-20261221-abcdefabcdef',
        ):
            self.assertFalse(mn.is_nightly_version(invalid), invalid)
        self.assertGreater(
            mn.version_key('2.0.0-nightly-20261221-aaaaaaaaaaaa'),
            mn.version_key('2.0.0-nightly-20261220-ffffffffffff'))

    def test_bundle_validation_rejects_old_format_invalid_dates_and_date_mismatch(self):
        for index, version in enumerate((
                f'2.0.0-nightly-{KUAYUE_SHA[:12]}',
                '2.0.0-nightly-20260230-aaaaaaaaaaaa',
                '2.0.0-nightly-20261221-AAAAAAAAAAAA')):
            bundle, _, _ = build_bundle(self.root / f'invalid-{index}', version=version)
            with self.assertRaises(mn.PublicationError, msg=version):
                mn.load_bundle(bundle)
        _, manifest, _ = build_bundle(self.root / 'mismatched-date')
        self.assertEqual(manifest['version'], VERSION)
        mismatched = dict(manifest, nightlyDate='20261220')
        with self.assertRaises(mn.PublicationError):
            mn.validate_manifest(mismatched)


TRANSIENT_429 = """FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':modules:library:compileJava'.
> Could not resolve all files for configuration ':compileClasspath'.
   > Could not download gson-2.10.1.jar (com.google.code.gson:gson:2.10.1)
      > Could not get 'https://repo.maven.apache.org/maven2/com/google/code/gson/gson/2.10.1/gson-2.10.1.pom'. Received status code 429 from server: Too Many Requests

* Try:
> Run with --stacktrace option to get the stack trace.
"""

TRANSIENT_503 = """FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':modules:gradle-plugin:compileJava'.
> Could not resolve all files for configuration ':compileClasspath'.
   > Could not get 'https://plugins.gradle.org/m2/com/google/code/gson/gson/2.10.1/gson-2.10.1.pom'. Received status code 503 from server: Service Unavailable

* Try:
> Run with --stacktrace option to get the stack trace.
"""

TRANSIENT_TIMEOUT = """FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':compileJava'.
> Could not resolve all files for configuration ':compileClasspath'.
   > Could not download gson-2.10.1.jar (com.google.code.gson:gson:2.10.1)
      > Read timed out

* Try:
> Run with --stacktrace option to get the stack trace.
"""


class GradleRetryTests(unittest.TestCase):
    def test_transient_dependency_download_classification(self):
        for output in (TRANSIENT_429, TRANSIENT_503, TRANSIENT_TIMEOUT,
                       'Could not resolve org.example:lib:1.0.\nConnection reset'):
            self.assertTrue(gr.is_transient_download_error(output), output[:80])
        self.assertFalse(gr.is_transient_download_error('Build succeeded with No test functions'))
        self.assertFalse(gr.is_transient_download_error(
            'Could not get https://repo.maven.apache.org/maven2/x.pom. Received status code 404 from server'))
        for status in (401, 403):
            self.assertFalse(gr.is_transient_download_error(
                f"Could not get 'https://repo.maven.apache.org/maven2/x.pom'. "
                f'Received status code {status} from server'))

    def test_compilation_and_test_failures_never_retry(self):
        compile_failure = (
            "> Task :compileJava FAILED\n"
            "Could not get 'https://repo.maven.apache.org/maven2/x.pom'. Received status code 429 from server: Too Many Requests\n"
            "FAILURE: Build failed with an exception.\n\n"
            "* What went wrong:\n"
            "Execution failed for task ':compileJava'.\n"
            "> Compilation failed; see the compiler error output for details.\n\n"
            "* Try:\n> Run with --stacktrace option to get the stack trace.\n"
        )
        test_failure = (
            "FAILURE: Build failed with an exception.\n\n"
            "* What went wrong:\n"
            "Execution failed for task ':test'.\n"
            "> There were failing tests. See the report at: file:///tmp/report (status code 429)\n\n"
            "* Try:\n> Run with --stacktrace option to get the stack trace.\n"
        )
        assertion_failure = (
            "FAILURE: Build failed with an exception.\n\n"
            "* What went wrong:\n"
            "Execution failed for task ':test'.\n"
            "> java.lang.AssertionError: expected Could not get status code 503\n\n"
            "* Try:\n> Run with --stacktrace option to get the stack trace.\n"
        )
        for output in (compile_failure, test_failure, assertion_failure):
            self.assertFalse(gr.is_transient_download_error(output), output[:120])

    def test_three_attempts_then_success_with_five_and_ten_second_delays(self):
        calls = []
        sleeps = []
        outcomes = [
            {'returnCode': 1, 'output': TRANSIENT_429, 'timedOut': False},
            {'returnCode': 1, 'output': TRANSIENT_503, 'timedOut': False},
            {'returnCode': 0, 'output': 'BUILD SUCCESSFUL', 'timedOut': False},
        ]

        def fake_execute(command, **kwargs):
            calls.append((list(command), kwargs))
            return dict(outcomes[len(calls) - 1])

        result = gr.run_with_retries(['./gradlew', 'build'], cwd='Lattice', timeout=99,
                                     sleep=sleeps.append, execute=fake_execute)
        self.assertEqual(len(calls), 3)
        self.assertEqual(sleeps, [5, 10])
        self.assertEqual(result['returnCode'], 0)
        self.assertEqual(result['attempts'], 3)
        self.assertFalse(result['transientFailure'])
        self.assertEqual(calls[0][0], ['./gradlew', 'build'])
        self.assertEqual(calls[0][1]['cwd'], 'Lattice')
        self.assertEqual(calls[0][1]['timeout'], 99)

    def test_non_transient_failures_return_without_retry(self):
        for output in (
            "FAILURE: Build failed with an exception.\n* What went wrong:\n> Compilation failed; see the compiler error output\n* Try:\n",
            "FAILURE: Build failed with an exception.\n* What went wrong:\n> There were failing tests. See the report at: x\n* Try:\n",
            "Could not get 'https://plugins.gradle.org/m2/x.pom'. Received status code 401 from server",
            "Could not get 'https://repo.maven.apache.org/maven2/x.pom'. Received status code 403 from server",
        ):
            calls = []
            sleeps = []

            def fake_execute(command, **kwargs):
                calls.append(command)
                return {'returnCode': 1, 'output': output, 'timedOut': False}

            result = gr.run_with_retries(['./gradlew', 'build'], sleep=sleeps.append, execute=fake_execute)
            self.assertEqual(len(calls), 1, output)
            self.assertEqual(sleeps, [])
            self.assertEqual(result['returnCode'], 1)
            self.assertEqual(result['attempts'], 1)
            self.assertFalse(result['transientFailure'])

    def test_exhausted_retries_preserve_last_output(self):
        calls = []
        outputs = [TRANSIENT_429, TRANSIENT_503, TRANSIENT_TIMEOUT]
        sleeps = []

        def fake_execute(command, **kwargs):
            calls.append(command)
            return {'returnCode': 1, 'output': outputs[len(calls) - 1], 'timedOut': False}

        result = gr.run_with_retries(['./gradlew', 'build'], sleep=sleeps.append, execute=fake_execute)
        self.assertEqual(len(calls), 3)
        self.assertEqual(sleeps, [5, 10])
        self.assertEqual(result['returnCode'], 1)
        self.assertEqual(result['attempts'], 3)
        self.assertEqual(result['output'], outputs[-1])
        self.assertTrue(result['transientFailure'])

    def test_timed_out_attempts_are_retried(self):
        calls = []
        sleeps = []
        outcomes = [
            {'returnCode': gr.TIMEOUT_RETURN_CODE, 'output': '', 'timedOut': True},
            {'returnCode': 0, 'output': 'ok', 'timedOut': False},
        ]

        def fake_execute(command, **kwargs):
            calls.append(command)
            return dict(outcomes[len(calls) - 1])

        result = gr.run_with_retries(['./gradlew', 'build'], timeout=1, sleep=sleeps.append,
                                     execute=fake_execute)
        self.assertEqual(len(calls), 2)
        self.assertEqual(sleeps, [5])
        self.assertEqual(result['returnCode'], 0)

    def test_execute_command_reports_real_timeout(self):
        result = gr.execute_command(
            [sys.executable, '-c', "import time; print('started', flush=True); time.sleep(5)"],
            timeout=0.2)
        self.assertTrue(result['timedOut'])
        self.assertEqual(result['returnCode'], gr.TIMEOUT_RETURN_CODE)
        self.assertIn('started', result['output'])

    def test_parse_cli_accepts_cwd_timeout_and_double_dash(self):
        cwd, timeout, command = gr.parse_cli(
            ['--cwd', 'Lattice', '--timeout', '12', '--', './gradlew', 'build', '-x', 'test', '--no-daemon'])
        self.assertEqual(cwd, 'Lattice')
        self.assertEqual(timeout, 12)
        self.assertEqual(command, ['./gradlew', 'build', '-x', 'test', '--no-daemon'])
        cwd, timeout, command = gr.parse_cli(['./gradlew', ':build'])
        self.assertEqual((cwd, timeout, command), ('', None, ['./gradlew', ':build']))
        with self.assertRaises(ValueError):
            gr.parse_cli(['--unknown', '--', './gradlew'])
        with self.assertRaises(ValueError):
            gr.parse_cli(['--'])


class FixtureRunnerMirrorTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        (self.root / 'gradlew').write_text('#!/bin/sh\n')
        self.fixture_dir = self.root / '.github/ci/fixtures/published-mod'
        self.fixture_dir.mkdir(parents=True)
        self.mirror = self.root / '.github/ci/maven-mirror.gradle'
        self.runtime_mods = self.root / 'runtime-mods'
        self.runtime_mods.mkdir()

    def tearDown(self):
        self.temp.cleanup()

    def run_fixture(self, *, mirror, outcome=None):
        if mirror:
            self.mirror.write_text('// mirror\n')
        elif self.mirror.exists():
            self.mirror.unlink()
        captured = {}

        def fake_run_with_retries(command, **kwargs):
            captured['command'] = command
            captured['kwargs'] = kwargs
            return dict(outcome or {'returnCode': 0, 'output': 'fixture output', 'attempts': 2,
                                    'timedOut': False})

        gm = self.root / ('gradle-home-with-mirror' if mirror else 'gradle-home-without-mirror')
        env = {'KUAYUE_MAVEN_USERNAME': 'user', 'KUAYUE_MAVEN_PASSWORD': 'secret', 'GITHUB_TOKEN': 'token'}
        with mock.patch.dict(os.environ, env, clear=False):
            with mock.patch.object(mn.gradle_retry, 'run_with_retries', side_effect=fake_run_with_retries):
                result = mn.default_fixture_runner(
                    self.root, self.fixture_dir, 'https://maven.kycraft.cn/maven/nightly/',
                    VERSION, self.runtime_mods, gm, timeout=77)
        return captured, result, gm

    def test_fixture_command_includes_existing_absolute_init_script(self):
        captured, result, gradle_home = self.run_fixture(mirror=True)
        command = captured['command']
        self.assertEqual(command[:2], ['bash', str((self.root / 'gradlew').resolve())])
        self.assertIn('--init-script', command)
        index = command.index('--init-script')
        init_script = Path(command[index + 1])
        self.assertTrue(init_script.is_absolute())
        self.assertEqual(init_script, self.mirror.resolve())
        self.assertTrue(init_script.is_file())
        self.assertIn('-p', command)
        self.assertIn('--no-daemon', command)
        self.assertIn('--refresh-dependencies', command)
        self.assertIn('resolveKuayue', command)
        self.assertIn('publishedModSmoke', command)
        self.assertIn(f'-PkuayueVersion={VERSION}', command)
        self.assertIn('-PkuayueRepositoryUrl=https://maven.kycraft.cn/maven/nightly/', command)
        self.assertIn(f'-PkuayueRuntimeModsDir={self.runtime_mods.resolve()}', command)
        kwargs = captured['kwargs']
        self.assertEqual(kwargs['cwd'], self.root.resolve())
        self.assertEqual(kwargs['timeout'], 77)
        self.assertEqual(kwargs['env']['GRADLE_USER_HOME'], str(gradle_home.resolve()))
        self.assertEqual(kwargs['env']['GRADLE_OPTS'], '-Dorg.gradle.jvmargs=-Xmx2g')
        self.assertNotIn('KUAYUE_MAVEN_USERNAME', kwargs['env'])
        self.assertNotIn('KUAYUE_MAVEN_PASSWORD', kwargs['env'])
        self.assertNotIn('GITHUB_TOKEN', kwargs['env'])
        self.assertEqual(result['exitCode'], 0)
        self.assertEqual(result['stdoutTail'], 'fixture output')
        self.assertEqual(result['attempts'], 2)
        self.assertFalse(result['timedOut'])

    def test_fixture_command_omits_init_script_when_mirror_missing(self):
        captured, result, _ = self.run_fixture(mirror=False)
        self.assertNotIn('--init-script', captured['command'])
        self.assertEqual(captured['command'][:3], ['bash', str((self.root / 'gradlew').resolve()), '-p'])
        self.assertEqual(result['exitCode'], 0)

    def test_fixture_runner_resolves_relative_directories_and_mirror(self):
        self.mirror.write_text('// mirror\n')
        captured = {}
        previous = os.getcwd()
        os.chdir(self.root.parent)
        try:
            def fake_run_with_retries(command, **kwargs):
                captured['command'] = command
                captured['kwargs'] = kwargs
                return {'returnCode': 0, 'output': 'ok', 'attempts': 1, 'timedOut': False}

            with mock.patch.object(mn.gradle_retry, 'run_with_retries', side_effect=fake_run_with_retries):
                result = mn.default_fixture_runner(
                    Path(self.root.name),
                    Path(self.root.name) / '.github/ci/fixtures/published-mod',
                    'https://maven.kycraft.cn/maven/nightly/', VERSION,
                    Path(self.root.name) / 'runtime-mods',
                    Path(self.root.name) / 'relative-gradle-home', timeout=55)
        finally:
            os.chdir(previous)
        command = captured['command']
        init_script = Path(command[command.index('--init-script') + 1])
        self.assertTrue(init_script.is_absolute())
        self.assertEqual(init_script, self.mirror.resolve())
        project_arg = Path(command[command.index('-p') + 1])
        self.assertTrue(project_arg.is_absolute())
        self.assertEqual(project_arg, self.fixture_dir.resolve())
        runtime_arg = next(part for part in command if part.startswith('-PkuayueRuntimeModsDir='))
        runtime_path = Path(runtime_arg.split('=', 1)[1])
        self.assertTrue(runtime_path.is_absolute())
        self.assertEqual(runtime_path, self.runtime_mods.resolve())
        self.assertTrue(runtime_path.is_dir())
        self.assertTrue(Path(captured['kwargs']['cwd']).is_absolute())
        self.assertEqual(Path(captured['kwargs']['cwd']), self.root.resolve())
        self.assertEqual(captured['kwargs']['timeout'], 55)
        self.assertEqual(captured['kwargs']['env']['GRADLE_USER_HOME'],
                         str((self.root / 'relative-gradle-home').resolve()))
        self.assertEqual(result['exitCode'], 0)

    def test_fixture_runner_rejects_missing_runtime_mods_directory(self):
        self.runtime_mods.rmdir()
        with self.assertRaises(mn.PublicationError):
            self.run_fixture(mirror=True)

    def test_fixture_failure_preserves_last_output_and_attempts(self):
        outcome = {'returnCode': 1, 'output': 'first line\nlast failure line\n', 'attempts': 3,
                   'timedOut': False}
        captured, result, _ = self.run_fixture(mirror=True, outcome=outcome)
        self.assertIn('--init-script', captured['command'])
        self.assertEqual(result['exitCode'], 1)
        self.assertEqual(result['attempts'], 3)
        self.assertIn('last failure line', result['stdoutTail'])
        self.assertIn('last failure line', result['output'])
        self.assertEqual(result['stderrTail'], '')

class PublicVerificationRelativePathTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.server = FakeMavenServer()
        self.bundle, self.manifest, self.files = build_bundle(self.root)
        self.receipt_path = self.root / 'publication-receipt.json'
        mn.publish(
            self.bundle, self.server.base, self.receipt_path,
            allowed_base=self.server.base, username='user', password='password',
            backoff=0, sleep=lambda _: None,
        )
        self.workdir = self.root / 'runner-workspace'
        self.workdir.mkdir()
        (self.root / '.github/ci/fixtures/published-mod').mkdir(parents=True)

    def tearDown(self):
        self.server.close()
        self.temp.cleanup()

    def verify_with(self, bundle_argument, *, gradle_home_argument):
        captured = {}

        def fake_fixture(root, fixture_dir, repository_url, version, runtime_mods_dir, gradle_user_home):
            captured.update({
                'root': Path(root),
                'fixture_dir': Path(fixture_dir),
                'repository_url': repository_url,
                'version': version,
                'runtime_mods_dir': Path(runtime_mods_dir),
                'gradle_user_home': Path(gradle_user_home),
            })
            return {'exitCode': 0, 'command': ['gradle'], 'stdoutTail': '', 'stderrTail': '',
                    'attempts': 1, 'timedOut': False}

        evidence_path = self.root / 'public-verification.json'
        previous = os.getcwd()
        os.chdir(self.workdir)
        try:
            evidence = mn.verify_public(
                bundle_argument, self.server.base, self.receipt_path,
                allowed_base=self.server.base, fixture_runner=fake_fixture,
                root=Path('..'), gradle_user_home=gradle_home_argument,
                destination=evidence_path, sleep=lambda _: None, backoff=0,
            )
        finally:
            os.chdir(previous)
        self.assertTrue(evidence['success'])
        return captured

    def assert_normalized(self, captured):
        bundle = (self.root / 'bundle').resolve()
        runtime_mods = (bundle / 'runtime-mods').resolve()
        self.assertTrue(captured['root'].is_absolute())
        self.assertEqual(captured['root'], self.root.resolve())
        self.assertTrue(captured['fixture_dir'].is_absolute())
        self.assertEqual(captured['fixture_dir'], (self.root / '.github/ci/fixtures/published-mod').resolve())
        self.assertTrue(captured['runtime_mods_dir'].is_absolute())
        self.assertEqual(captured['runtime_mods_dir'], runtime_mods)
        self.assertTrue(captured['runtime_mods_dir'].is_dir())
        self.assertTrue((captured['runtime_mods_dir'] / 'lattice-1.0.0.jar').is_file())
        self.assertTrue(captured['gradle_user_home'].is_absolute())
        self.assertEqual(captured['repository_url'], self.server.base)
        self.assertEqual(captured['version'], VERSION)

    def test_relative_bundle_and_relative_gradle_home_are_resolved(self):
        relative_bundle = os.path.relpath(self.bundle, self.workdir)
        self.assertFalse(Path(relative_bundle).is_absolute())
        captured = self.verify_with(relative_bundle, gradle_home_argument='relative-gradle-home')
        self.assert_normalized(captured)
        self.assertEqual(captured['gradle_user_home'], (self.workdir / 'relative-gradle-home').resolve())

    def test_absolute_bundle_path_stays_absolute(self):
        captured = self.verify_with(str(self.bundle), gradle_home_argument=self.root / 'abs-gradle-home')
        self.assert_normalized(captured)
        self.assertEqual(captured['gradle_user_home'], (self.root / 'abs-gradle-home').resolve())



if __name__ == '__main__':
    unittest.main()
