import contextlib
import io
import json
import os
import shutil
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import pipeline as pl
import maven_nightly as mn
from test_maven_nightly import (
    GROUP, ARTIFACT, KUAYUE_SHA, LATTICE_SHA, BUILD_DATE, LATTICE_NIGHTLY_VERSION, VERSION,
    build_bundle, make_pom, make_jar,
)


def write_lock(path, *, policy='pinned-source', kuayue_sha=KUAYUE_SHA, lattice_sha=LATTICE_SHA, **extra):
    lock = {
        'schema': 1,
        'policy': policy,
        'kuayueRepository': 'KuaYueTeam/KuaYue',
        'kuayueRef': 'refs/heads/main',
        'kuayueSha': kuayue_sha,
        'latticeRepository': 'LatticeTeam/Lattice',
        'latticeRef': 'refs/heads/master',
        'latticeSha': lattice_sha,
    }
    lock.update(extra)
    Path(path).write_text(json.dumps(lock, indent=2) + '\n')


def write_plan(path, *, version=VERSION, kuayue_sha=KUAYUE_SHA, lattice_sha=LATTICE_SHA,
               nightly_date=BUILD_DATE, **extra):
    plan = {
        'schema': 1,
        'groupId': GROUP,
        'artifactId': ARTIFACT,
        'version': version,
        'nightlyDate': nightly_date,
        'repository': 'nightly',
        'kuayueSha': kuayue_sha,
        'latticeSha': lattice_sha,
    }
    plan.update(extra)
    Path(path).write_text(json.dumps(plan, indent=2) + '\n')


class PipelineStageTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.repo = self.root / 'repo'
        self.repo.mkdir()
        (self.repo / 'gradle.properties').write_text('mod_version=2.0.0\n')
        self.lock = self.root / 'source-lock.json'
        write_lock(self.lock)
        self.plan = self.root / 'nightly-plan.json'
        write_plan(self.plan)
        self.staging = self.root / 'staging'
        self.bundle = self.root / 'bundle'
        self.pom_bytes = make_pom()
        self.jar_bytes = make_jar()
        version_dir = self.staging / 'cn/kycraft/kuayue/kuayue' / VERSION
        version_dir.mkdir(parents=True)
        (version_dir / f'kuayue-{VERSION}.pom').write_bytes(self.pom_bytes)
        (version_dir / f'kuayue-{VERSION}.jar').write_bytes(self.jar_bytes)
        libs = self.repo / 'distribution/build/libs'
        libs.mkdir(parents=True)
        (libs / f'kuayue-{VERSION}.jar').write_bytes(self.jar_bytes)
        mods = self.repo / 'distribution/build/published-jar-check/mods'
        mods.mkdir(parents=True)
        (mods / f'kuayue-{VERSION}.jar').write_bytes(self.jar_bytes)
        (mods / 'lattice-1.0.0.jar').write_bytes(b'lattice-runtime')
        (mods / 'create-6.0.10.jar').write_bytes(b'create-runtime')

    def tearDown(self):
        self.temp.cleanup()

    def stage(self, fixture_runner=None, checks=None):
        args = types.SimpleNamespace(
            lock=str(self.lock), plan=str(self.plan), staging=str(self.staging),
            bundle=str(self.bundle), root=str(self.repo),
            check=checks if checks is not None else
            ['build', 'checkFeatureBoundaries', 'integrationTest', 'publishedJarCheck'],
        )
        runner = fixture_runner or (lambda *a, **k: {'exitCode': 0, 'command': ['gradle']})
        with contextlib.redirect_stdout(io.StringIO()):
            return pl.stage(args, fixture_runner=runner)

    def test_stage_builds_verified_deterministic_bundle(self):
        fixture_calls = []

        def runner(root, fixture_dir, repository_url, version, runtime_mods_dir, gradle_user_home):
            fixture_calls.append((root, fixture_dir, repository_url, version, runtime_mods_dir, gradle_user_home))
            return {'exitCode': 0, 'command': ['bash', 'gradlew'], 'stdoutTail': '', 'stderrTail': ''}

        first_manifest, first_verification = self.stage(fixture_runner=runner)
        first_manifest_bytes = (self.bundle / 'manifest.json').read_bytes()
        self.assertEqual(first_manifest['version'], VERSION)
        self.assertEqual(first_manifest['latticeSha'], LATTICE_SHA)
        self.assertEqual(first_manifest['policy'], 'pinned-source')
        self.assertTrue(first_verification['success'])
        self.assertTrue(first_verification['bundleManifestSha256'])
        self.assertIn('localStagingFixture', first_verification['checks'])
        self.assertTrue((self.bundle / 'maven/cn/kycraft/kuayue/kuayue' / VERSION / f'kuayue-{VERSION}.pom').is_file())
        self.assertTrue((self.bundle / 'maven/cn/kycraft/kuayue/kuayue' / VERSION / f'kuayue-{VERSION}.jar').is_file())
        self.assertTrue((self.bundle / 'maven/cn/kycraft/kuayue/kuayue/maven-metadata.xml').is_file())
        self.assertTrue((self.bundle / 'runtime-mods/lattice-1.0.0.jar').is_file())
        self.assertEqual(first_manifest['runtimeMods'][0]['name'], 'create-6.0.10.jar')
        self.assertEqual(len(first_manifest['runtimeMods']), 2)
        self.assertEqual(fixture_calls[0][2], self.staging.resolve().as_uri() + '/')
        self.assertEqual(fixture_calls[0][3], VERSION)
        self.assertTrue((fixture_calls[0][4] / 'lattice-1.0.0.jar').is_file())
        loaded = mn.load_bundle(self.bundle)
        self.assertEqual(loaded['manifest']['version'], VERSION)

        # A second cold run of the same inputs creates identical fixed bytes and manifest.
        shutil.rmtree(self.bundle)
        self.stage(fixture_runner=runner)
        second_manifest_bytes = (self.bundle / 'manifest.json').read_bytes()
        self.assertEqual(first_manifest_bytes, second_manifest_bytes)

    def test_stage_uses_staged_metadata_when_present(self):
        metadata = self.staging / 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
        metadata.parent.mkdir(parents=True, exist_ok=True)
        metadata_bytes = (
            b'<?xml version="1.0" encoding="UTF-8"?>\n'
            b'<metadata><groupId>cn.kycraft.kuayue</groupId><artifactId>kuayue</artifactId>'
            b'<versioning><latest>' + VERSION.encode() + b'</latest><versions><version>'
            + VERSION.encode() + b'</version></versions></versioning></metadata>\n'
        )
        metadata.write_bytes(metadata_bytes)
        self.stage()
        self.assertEqual((self.bundle / 'maven/cn/kycraft/kuayue/kuayue/maven-metadata.xml').read_bytes(), metadata_bytes)

    def test_stage_validates_plan_lock_version_and_checklist(self):
        write_plan(self.plan, kuayue_sha='d' * 40)
        with self.assertRaises(pl.StageError):
            self.stage()
        write_plan(self.plan, version=f'2.0.0-nightly-{BUILD_DATE}-000000000000')
        with self.assertRaises(pl.StageError):
            self.stage()
        write_plan(self.plan, version=f'2.0.0-nightly-20261220-{KUAYUE_SHA[:12]}')
        with self.assertRaises(pl.StageError):
            self.stage()
        write_plan(self.plan, nightly_date='20260230')
        with self.assertRaises(pl.StageError):
            self.stage()
        write_plan(self.plan, version=f'2.0.0-nightly-{KUAYUE_SHA[:12]}')
        with self.assertRaises(pl.StageError):
            self.stage()
        write_plan(self.plan)
        with self.assertRaises(pl.StageError):
            self.stage(checks=['build', 'integrationTest'])
        self.assertFalse((self.bundle / 'manifest.json').exists())

    def test_stage_rejects_jar_mismatch_and_bad_pom(self):
        launched = self.repo / 'distribution/build/published-jar-check/mods' / f'kuayue-{VERSION}.jar'
        launched.write_bytes(self.jar_bytes + b'other')
        with self.assertRaises(pl.StageError):
            self.stage()
        launched.write_bytes(self.jar_bytes)
        dist = self.repo / 'distribution/build/libs' / f'kuayue-{VERSION}.jar'
        dist.write_bytes(self.jar_bytes + b'other')
        with self.assertRaises(pl.StageError):
            self.stage()
        dist.write_bytes(self.jar_bytes)
        pom_path = self.staging / 'cn/kycraft/kuayue/kuayue' / VERSION / f'kuayue-{VERSION}.pom'
        pom_path.write_bytes(make_pom(lattice_sha='e' * 40))
        with self.assertRaises(pl.StageError):
            self.stage()

    def test_stage_normalizes_relative_staging_bundle_and_fixture_paths(self):
        captured = {}

        def runner(root, fixture_dir, repository_url, version, runtime_mods_dir, gradle_user_home):
            captured.update({
                'root': Path(root), 'fixture_dir': Path(fixture_dir),
                'runtime_mods_dir': Path(runtime_mods_dir),
                'gradle_user_home': Path(gradle_user_home),
                'version': version,
            })
            return {'exitCode': 0, 'command': ['gradle'], 'stdoutTail': '', 'stderrTail': ''}

        args = types.SimpleNamespace(
            lock='source-lock.json', plan='nightly-plan.json', staging='staging',
            bundle='relative-bundle', root='repo',
            check=['build', 'checkFeatureBoundaries', 'integrationTest', 'publishedJarCheck'],
        )
        previous = os.getcwd()
        os.chdir(self.root)
        try:
            with contextlib.redirect_stdout(io.StringIO()):
                pl.stage(args, fixture_runner=runner)
        finally:
            os.chdir(previous)
        self.assertTrue(captured['root'].is_absolute())
        self.assertEqual(captured['root'], self.repo.resolve())
        self.assertTrue(captured['fixture_dir'].is_absolute())
        self.assertEqual(captured['fixture_dir'], (self.repo / '.github/ci/fixtures/published-mod').resolve())
        self.assertTrue(captured['runtime_mods_dir'].is_absolute())
        self.assertEqual(captured['runtime_mods_dir'], (self.root / 'relative-bundle/runtime-mods').resolve())
        self.assertTrue(captured['runtime_mods_dir'].is_dir())
        self.assertTrue(captured['gradle_user_home'].is_absolute())
        self.assertTrue((self.root / 'relative-bundle/manifest.json').is_file())
        self.assertTrue((self.root / 'relative-bundle/verification.json').is_file())

    def test_stage_fails_when_local_fixture_fails(self):
        with self.assertRaises(pl.StageError):
            self.stage(fixture_runner=lambda *a, **k: {'exitCode': 1, 'stderrTail': 'boom'})
        self.assertFalse((self.bundle / 'manifest.json').exists())

    def test_stage_maven_policy_requires_lattice_version(self):
        write_lock(self.lock, policy='maven', latticeMaven={
            'groupId': 'cn.kycraft.lattice', 'artifactId': 'lattice',
            'version': LATTICE_NIGHTLY_VERSION,
            'repositoryUrl': 'https://maven.kycraft.cn/maven/nightly/',
        })
        write_plan(self.plan)
        with self.assertRaises(pl.StageError):
            self.stage()
        write_plan(self.plan, latticeVersion=LATTICE_NIGHTLY_VERSION)
        pom_path = self.staging / 'cn/kycraft/kuayue/kuayue' / VERSION / f'kuayue-{VERSION}.pom'
        pom_path.write_bytes(make_pom(lattice_version=LATTICE_NIGHTLY_VERSION))
        manifest, _ = self.stage()
        self.assertEqual(manifest['latticeVersion'], LATTICE_NIGHTLY_VERSION)
        self.assertEqual(manifest['latticeMaven']['version'], LATTICE_NIGHTLY_VERSION)


class CacheKeyTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.k = self.root / 'KuaYue'
        self.l = self.root / 'Lattice'
        for repo, marker in ((self.k, b'root'), (self.l, b'lattice')):
            (repo / 'gradle/wrapper').mkdir(parents=True)
            (repo / 'gradlew').write_bytes(b'#!/bin/sh\n')
            (repo / 'gradlew').chmod(0o755)
            (repo / 'gradle.properties').write_text('name=value\n')
            (repo / 'build.gradle').write_bytes(marker + b'\n')
            (repo / 'gradle/wrapper/gradle-wrapper.properties').write_text('distributionUrl=gradle-8.14.3\n')
            (repo / 'gradle/publication-channel.gradle').write_text('// channel\n')
            (repo / 'modules/core').mkdir(parents=True)
            (repo / 'modules/core/build.gradle').write_text('plugins {}\n')
            (repo / 'build/output').mkdir(parents=True)
            (repo / 'build/output/ignored.gradle').write_text('must be ignored\n')
        (self.k / '.github/ci').mkdir(parents=True)
        (self.k / '.github/ci/lattice.lock.json').write_text('{"sha":"abc"}\n')

    def tearDown(self):
        self.temp.cleanup()

    def key(self, policy='pinned-source', **kwargs):
        output_file = self.root / 'github_output'
        output_file.unlink(missing_ok=True)
        args = types.SimpleNamespace(
            policy=policy, lattice_version=kwargs.get('lattice_version', ''),
            lattice_url=kwargs.get('lattice_url', ''),
            kuayue_root=str(kwargs.get('kuayue_root', self.k)),
            lattice_root=str(kwargs.get('lattice_root', self.l)),
            os_name='Linux', arch='X64',
        )
        with mock.patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}, clear=False):
            with contextlib.redirect_stdout(io.StringIO()):
                key = pl.cache_key(args)
        self.assertIn(f'key={key}\n', output_file.read_text())
        return key

    def test_cache_key_stable_and_sensitive_to_configuration(self):
        key1 = self.key()
        key2 = self.key()
        self.assertEqual(key1, key2)
        self.assertRegex(key1, r'^kuayue-deps-v1-Linux-X64-jdk21-source-[0-9a-f]{64}$')
        (self.k / 'build.gradle').write_text('root\nplugins {}\n')
        key3 = self.key()
        self.assertNotEqual(key1, key3)

    def test_maven_mode_uses_version_and_url_and_allows_missing_lattice_checkout(self):
        source_key = self.key()
        maven_key1 = self.key(policy='maven', lattice_version=LATTICE_NIGHTLY_VERSION,
                              lattice_url='https://maven.kycraft.cn/maven/nightly/',
                              lattice_root=self.root / 'missing-lattice')
        self.assertRegex(maven_key1, r'^kuayue-deps-v1-Linux-X64-jdk21-maven-[0-9a-f]{64}$')
        self.assertNotEqual(source_key.replace('source', 'maven'), maven_key1)
        maven_key2 = self.key(policy='maven', lattice_version='1.0.1-nightly-20261221-abcdefabcdef',
                              lattice_url='https://maven.kycraft.cn/maven/nightly/',
                              lattice_root=self.root / 'missing-lattice')
        self.assertNotEqual(maven_key1, maven_key2)
        maven_key3 = self.key(policy='maven', lattice_version=LATTICE_NIGHTLY_VERSION,
                              lattice_url='https://maven.kycraft.cn/maven/snapshots/',
                              lattice_root=self.root / 'missing-lattice')
        self.assertNotEqual(maven_key1, maven_key3)

    def test_cache_key_validation_failures(self):
        with self.assertRaises(pl.StageError):
            self.key(policy='maven')
        with self.assertRaises(pl.StageError):
            self.key(policy='maven', lattice_version='bad version', lattice_url='https://maven.kycraft.cn/maven/nightly/')
        with self.assertRaises(pl.StageError):
            self.key(policy='maven', lattice_version='1.0.0', lattice_url='http://maven.kycraft.cn/maven/nightly/')
        with self.assertRaises(pl.StageError):
            self.key(policy='pinned-source', lattice_root=self.root / 'missing')
        with self.assertRaises(pl.StageError):
            self.key(policy='invalid')


class SummaryTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.lock = self.root / 'source-lock.json'
        write_lock(self.lock)
        self.bundle, self.manifest, _ = build_bundle(self.root)
        self.receipt = self.root / 'receipt.json'
        self.receipt.write_text(json.dumps({
            'schema': 1, 'status': 'already-published-other-lattice',
            'existingCoordinate': {'kuayueSha': KUAYUE_SHA, 'latticeSha': 'c' * 40},
        }))
        self.evidence = self.root / 'public-verification.json'
        self.evidence.write_text(json.dumps({
            'schema': 1, 'success': True, 'status': 'verified',
            'fixture': {'exitCode': 0},
        }))

    def tearDown(self):
        self.temp.cleanup()

    def test_summary_contains_sources_candidate_status_and_artifact_links(self):
        destination = self.root / 'summary.md'
        args = types.SimpleNamespace(
            stage='publish', result='success', destination=str(destination),
            lock=str(self.lock), manifest=str(self.bundle), receipt=str(self.receipt),
            evidence=str(self.evidence), message='stage note with `tick`\nand newline',
            artifact=['distribution=12345', 'receipt=99'],
        )
        env = {
            'GITHUB_SERVER_URL': 'https://github.com',
            'GITHUB_REPOSITORY': 'KuaYueTeam/KuaYue',
            'GITHUB_RUN_ID': '777',
            'GITHUB_RUN_ATTEMPT': '2',
        }
        with mock.patch.dict(os.environ, env, clear=False):
            with contextlib.redirect_stdout(io.StringIO()):
                text = pl.summary(args)
        self.assertEqual(destination.read_text(), text)
        self.assertIn('`publish`', text)
        self.assertIn('`pinned-source`', text)
        self.assertIn(KUAYUE_SHA, text)
        self.assertIn(LATTICE_SHA, text)
        self.assertIn(VERSION, text)
        self.assertIn('already-published-other-lattice', text)
        self.assertIn('verified', text)
        self.assertIn('stage note with tick and newline', text)
        self.assertIn('https://github.com/KuaYueTeam/KuaYue/actions/runs/777', text)
        self.assertIn('/artifacts/12345', text)
        self.assertIn('/artifacts/99', text)

    def test_summary_validation_and_missing_files(self):
        with self.assertRaises(pl.StageError):
            pl.summary(types.SimpleNamespace(
                stage='bad stage!', result='success', destination='', lock='', manifest='',
                receipt='', evidence='', message='', artifact=[]))
        with self.assertRaises(pl.StageError):
            pl.summary(types.SimpleNamespace(
                stage='verify', result='success', destination='', lock='', manifest='',
                receipt='', evidence='', message='', artifact=['bad']))
        with contextlib.redirect_stdout(io.StringIO()):
            text = pl.summary(types.SimpleNamespace(
                stage='verify', result='failure', destination='', lock=str(self.root / 'missing'),
                manifest=str(self.root / 'missing'), receipt=str(self.root / 'missing'),
                evidence=str(self.root / 'missing'), message='', artifact=[]))
        self.assertIn('`verify`', text)
        self.assertIn('`failure`', text)

    def test_cli_failure_returns_nonzero(self):
        code = pl.main(['stage', '--lock', str(self.root / 'missing'), '--plan', str(self.root / 'missing'),
                        '--staging', str(self.root), '--bundle', str(self.root / 'bundle')])
        self.assertEqual(code, 1)

class WorkflowMirrorRetryStaticTests(unittest.TestCase):
    def setUp(self):
        self.github = Path(__file__).resolve().parents[2] / '.github'

    def test_maven_mirror_script_targets_central_and_plugin_portal(self):
        text = (self.github / 'ci/maven-mirror.gradle').read_text()
        self.assertIn('https://maven-central.storage-download.googleapis.com/maven2/', text)
        self.assertIn("uri.host in ['repo.maven.apache.org', 'repo1.maven.org']", text)
        self.assertIn("path == '/maven2'", text)
        self.assertIn("uri.host == 'plugins.gradle.org' && path == '/m2'", text)
        self.assertIn('kuayueCiMavenCentralMirrorInstalled', text)
        self.assertIn("def mirrorName = 'kuayueCiMavenCentralMirror'", text)
        self.assertIn('repositoryDescriptorCopy', text)
        self.assertIn('repositoryContentDescriptor', text)
        self.assertNotIn('latticeCiMavenCentralMirror', text)

    def test_verify_workflow_installs_mirror_before_any_gradle_call(self):
        text = (self.github / 'workflows/reuse-verify-kuayue.yml').read_text()
        setup = text.index('- name: Setup JDK 21')
        mirror = text.index('- name: Configure Maven Central mirror for Gradle')
        first_gradle = text.index('./gradlew')
        self.assertLess(setup, mirror)
        self.assertLess(mirror, first_gradle)
        segment = text[mirror:first_gradle]
        for token in (
            'gradle_dir="${GRADLE_USER_HOME:-$HOME/.gradle}"',
            '"$gradle_dir/init.d"',
            'KuaYue/.github/ci/maven-mirror.gradle',
            '"$gradle_dir/init.d/kuayue-ci-mirror.gradle"',
        ):
            self.assertIn(token, segment)
        self.assertEqual(text.count('./gradlew'), 6)
        self.assertEqual(text.count('gradle_retry.py'), 6)
        self.assertIn('python3 ../KuaYue/.github/ci/gradle_retry.py -- ./gradlew build -x test --no-daemon', text)
        self.assertIn('LIBGL_ALWAYS_SOFTWARE=1 python3 .github/ci/gradle_retry.py --', text)
        for task in (':modules:build:build checkFeatureBoundaries',
                     ':modules:build:integrationTest',
                     ':modules:build:publishedJarCheck',
                     ':distribution:writeNightlyPlan',
                     ':modules:build:publish'):
            self.assertIn(task, text)

    def test_legacy_build_checks_out_the_locked_lattice_revision(self):
        text = (self.github / 'workflows/build.yml').read_text()
        self.assertIn('repository: LatticeTeam/Lattice', text)
        self.assertIn('ci.load_lattice_lock()["sha"]', text)
        self.assertIn("'feat/signal-system' || steps.lattice.outputs.sha", text)

    def test_rail_game_tests_retry_each_dependency_download_independently(self):
        script = (self.github / 'ci/rail_game_tests.sh').read_text()
        self.assertIn('env "$switch=1" python3 .github/ci/gradle_retry.py -- bash ./gradlew', script)
        for name in ('reuse-verify-kuayue.yml', 'build.yml'):
            self.assertIn('bash .github/ci/rail_game_tests.sh', (self.github / 'workflows' / name).read_text())

    def test_verify_workflow_passes_one_utc_date_to_every_gradle_step(self):
        text = (self.github / 'workflows/reuse-verify-kuayue.yml').read_text()
        self.assertIn('- name: Resolve UTC nightly build date', text)
        self.assertIn('echo "date=$(date -u +%Y%m%d)" >> "$GITHUB_OUTPUT"', text)
        self.assertEqual(text.count('-PkuayueNightlyDate=$NIGHTLY_DATE'), 5)
        self.assertEqual(text.count('NIGHTLY_DATE: ${{ steps.nightly_date.outputs.date }}'), 5)


if __name__ == '__main__':
    unittest.main()
