#!/usr/bin/env python3
"""Stage nightly Maven bundles, verification evidence, cache keys and step summaries."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import maven_nightly as mn  # noqa: E402
import resolve_inputs as ri  # noqa: E402

SCHEMA = 1
ROOT = Path(__file__).resolve().parents[2]
REQUIRED_STAGE_CHECKS = ('build', 'integrationTest', 'publishedJarCheck')
CHECK_RE = re.compile(r'^[A-Za-z0-9_-]+$')
ARTIFACT_NAME_RE = re.compile(r'^[A-Za-z0-9_.-]+$')
REPOSITORY_RE = re.compile(r'^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$')


class StageError(RuntimeError):
    pass


def output(name, value):
    value = str(value)
    if not re.fullmatch(r'[A-Za-z0-9_.-]+', name) or '\n' in value or '\r' in value:
        raise StageError('Invalid workflow output')
    if os.environ.get('GITHUB_OUTPUT'):
        with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as stream:
            stream.write(f'{name}={value}\n')


def write_json(path, value):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, sort_keys=True, indent=2) + '\n', encoding='utf-8')


def read_gradle_property(root, name, default=''):
    path = Path(root) / 'gradle.properties'
    if not path.is_file():
        return default
    for line in path.read_text(encoding='utf-8').splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith('#') or '=' not in stripped:
            continue
        key, value = stripped.split('=', 1)
        if key.strip() == name:
            return value.strip()
    return default


def read_lock(lock_path):
    lock = ri.read_json(lock_path, 'source lock')
    try:
        return ri.validate_record(lock)
    except ri.ResolveError as error:
        raise StageError(str(error)) from error


def validate_plan(plan_path, lock, root):
    plan = mn.read_json(plan_path, 'nightly plan')
    if not isinstance(plan, dict) or plan.get('schema') != SCHEMA:
        raise StageError('Nightly plan schema is unsupported')
    if plan.get('groupId') != mn.GROUP_ID or plan.get('artifactId') != mn.ARTIFACT_ID:
        raise StageError('Nightly plan coordinates do not match KuaYue')
    if plan.get('repository') != mn.REPOSITORY_ID:
        raise StageError('Nightly plan repository slug must be nightly')
    kuayue_sha = mn.validate_sha(plan.get('kuayueSha'), 'plan kuayueSha')
    lattice_sha = mn.validate_sha(plan.get('latticeSha'), 'plan latticeSha')
    if kuayue_sha != lock['kuayueSha'] or lattice_sha != lock['latticeSha']:
        raise StageError('Nightly plan SHAs do not match the source lock')
    base_version = read_gradle_property(root, 'mod_version', '2.0.0')
    if not re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+', base_version):
        raise StageError('mod_version in gradle.properties is not a base version')
    nightly_date = plan.get('nightlyDate')
    if not isinstance(nightly_date, str):
        raise StageError('Nightly plan nightlyDate is missing')
    try:
        mn.validate_build_date(nightly_date, 'plan nightlyDate')
    except mn.PublicationError as error:
        raise StageError(str(error)) from error
    expected_version = f'{base_version}-nightly-{nightly_date}-{kuayue_sha[:12]}'
    version = plan.get('version')
    if not isinstance(version, str) or version != expected_version or not mn.VERSION_RE.fullmatch(version):
        raise StageError('Nightly plan version does not match the publication version rule')
    if 'latticeVersion' in plan:
        lattice_version = plan['latticeVersion']
        if not isinstance(lattice_version, str) or not mn.VERSION_TOKEN_RE.fullmatch(lattice_version):
            raise StageError('Nightly plan latticeVersion is invalid')
    if lock['policy'] == 'maven':
        if plan.get('latticeVersion') != lock['latticeMaven']['version']:
            raise StageError('Nightly plan latticeVersion does not match the Maven source lock')
    return plan


def metadata_template(version):
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<metadata>\n'
        f'  <groupId>{mn.GROUP_ID}</groupId>\n'
        f'  <artifactId>{mn.ARTIFACT_ID}</artifactId>\n'
        '  <versioning>\n'
        f'    <latest>{version}</latest>\n'
        '    <versions>\n'
        f'      <version>{version}</version>\n'
        '    </versions>\n'
        '  </versioning>\n'
        '</metadata>\n'
    ).encode('utf-8')


def staging_file_uri(staging_dir):
    uri = Path(staging_dir).resolve().as_uri()
    return uri if uri.endswith('/') else uri + '/'


def stage(args, fixture_runner=None):
    root = Path(args.root or ROOT).resolve()
    lock = read_lock(args.lock)
    plan = validate_plan(args.plan, lock, root)
    version = plan['version']
    kuayue_sha = plan['kuayueSha']
    lattice_sha = plan['latticeSha']
    staging = Path(args.staging).resolve()
    if not staging.is_dir():
        raise StageError('Gradle staging directory does not exist')
    artifact_dir = staging / 'cn/kycraft/kuayue/kuayue' / version
    if not artifact_dir.is_dir():
        raise StageError('Gradle staging directory does not contain the planned Maven coordinate')
    expected_names = {
        f'kuayue-{version}.pom': 'pom',
        f'kuayue-{version}.jar': 'jar',
        f'kuayue-{version}.module': 'module',
    }
    sidecar_suffixes = ('.md5', '.sha1', '.sha256', '.sha512')
    fixed_files = {}
    for path in sorted(artifact_dir.iterdir()):
        if not path.is_file() or path.is_symlink():
            raise StageError(f'Unexpected non-file in Gradle staging directory: {path.name}')
        if path.name in expected_names:
            fixed_files[expected_names[path.name]] = path
        elif any(path.name.endswith(suffix) for suffix in sidecar_suffixes):
            continue
        else:
            raise StageError(f'Unexpected staged Maven file: {path.name}')
    for required_name in ('pom', 'jar'):
        if required_name not in fixed_files:
            raise StageError(f'Gradle staging is missing the {required_name.upper()} file')
    pom_bytes = fixed_files['pom'].read_bytes()
    jar_bytes = fixed_files['jar'].read_bytes()
    module_bytes = fixed_files['module'].read_bytes() if 'module' in fixed_files else None
    try:
        mn.validate_pom(pom_bytes, version, kuayue_sha, lattice_sha, plan.get('latticeVersion'))
        mn.validate_jar_manifest(jar_bytes, version)
    except mn.PublicationError as error:
        raise StageError(str(error)) from error

    metadata_paths = [
        staging / 'cn/kycraft/kuayue/kuayue/maven-metadata.xml',
    ]
    metadata_bytes = None
    for metadata_path in metadata_paths:
        if metadata_path.is_file() and not metadata_path.is_symlink():
            candidate = metadata_path.read_bytes()
            try:
                mn.validate_metadata(candidate, version, require_version=True)
            except mn.PublicationError as error:
                raise StageError(f'Staged maven-metadata.xml is invalid: {error}') from error
            metadata_bytes = candidate
            break
    if metadata_bytes is None:
        metadata_bytes = metadata_template(version)

    dist_jar = root / 'distribution/build/libs' / f'kuayue-{version}.jar'
    if not dist_jar.is_file():
        raise StageError(f'Built distribution JAR is missing: {dist_jar}')
    launched_dir = root / 'distribution/build/published-jar-check/mods'
    launched_jar = launched_dir / f'kuayue-{version}.jar'
    if not launched_jar.is_file():
        raise StageError(f'Published JAR launch check JAR is missing: {launched_jar}')
    staging_jar_sha = mn.sha256_hex(jar_bytes)
    if mn.file_sha256(dist_jar) != staging_jar_sha:
        raise StageError('Staged JAR bytes differ from the built distribution JAR')
    if mn.file_sha256(launched_jar) != staging_jar_sha:
        raise StageError('Staged JAR bytes differ from the JAR launched by publishedJarCheck')
    if not launched_dir.is_dir():
        raise StageError('publishedJarCheck mods directory is missing')
    runtime_mods = {}
    for path in sorted(launched_dir.iterdir()):
        if not path.is_file() or path.is_symlink() or not path.name.endswith('.jar'):
            continue
        if path.name == f'kuayue-{version}.jar':
            continue
        if not re.fullmatch(r'[A-Za-z0-9._+-]+\.jar', path.name):
            raise StageError('Unexpected runtime mod filename')
        if path.name in runtime_mods:
            raise StageError('Duplicate runtime mod filename')
        runtime_mods[path.name] = {'path': path, 'sha256': mn.file_sha256(path), 'size': path.stat().st_size}
    if not runtime_mods:
        raise StageError('publishedJarCheck recorded no external runtime mods')

    checks = list(args.check or [])
    if not checks or any(not CHECK_RE.fullmatch(check) for check in checks):
        raise StageError('Stage requires explicit verification check names')
    if not set(REQUIRED_STAGE_CHECKS).issubset(checks):
        raise StageError('Stage verification evidence is missing required build or runtime checks')

    bundle = Path(args.bundle).resolve()
    if bundle.exists():
        shutil.rmtree(bundle)
    bundle.mkdir(parents=True, exist_ok=True)
    maven_root = bundle / 'maven'
    version_dir = maven_root / 'cn/kycraft/kuayue/kuayue' / version
    version_dir.mkdir(parents=True, exist_ok=True)
    (version_dir / f'kuayue-{version}.pom').write_bytes(pom_bytes)
    (version_dir / f'kuayue-{version}.jar').write_bytes(jar_bytes)
    if module_bytes is not None:
        (version_dir / f'kuayue-{version}.module').write_bytes(module_bytes)
    metadata_bundle_path = maven_root / 'cn/kycraft/kuayue/kuayue/maven-metadata.xml'
    metadata_bundle_path.parent.mkdir(parents=True, exist_ok=True)
    metadata_bundle_path.write_bytes(metadata_bytes)
    runtime_bundle_dir = (bundle / 'runtime-mods').resolve()
    runtime_bundle_dir.mkdir(parents=True, exist_ok=True)
    for name, info in sorted(runtime_mods.items()):
        destination = runtime_bundle_dir / name
        shutil.copyfile(info['path'], destination)
        if mn.file_sha256(destination) != info['sha256']:
            raise StageError(f'Runtime mod copy changed bytes: {name}')

    repository_url = staging_file_uri(staging)
    temp_root = os.environ.get('RUNNER_TEMP') or tempfile.gettempdir()
    gradle_user_home = (Path(temp_root) / f'kuayue-stage-fixture-gradle-{os.getpid()}').resolve()
    runner = fixture_runner or mn.default_fixture_runner
    fixture_dir = (root / '.github/ci/fixtures/published-mod').resolve()
    fixture_result = runner(root, fixture_dir, repository_url, version, runtime_bundle_dir, gradle_user_home)
    if not isinstance(fixture_result, dict) or fixture_result.get('exitCode') != 0:
        tail = ''
        if isinstance(fixture_result, dict):
            tail = (fixture_result.get('stderrTail') or fixture_result.get('stdoutTail') or '')[-1000:]
        raise StageError(f'Local staging consumer fixture failed{": " + tail if tail else ""}')

    files = {}
    for path in sorted(bundle.rglob('*')):
        if path.is_symlink():
            raise StageError('Staged bundle must not contain symlinks')
        if path.is_file():
            relative = path.relative_to(bundle).as_posix()
            files[relative] = {'size': path.stat().st_size, 'sha256': mn.file_sha256(path)}
    manifest = {
        'schema': SCHEMA,
        'groupId': mn.GROUP_ID,
        'artifactId': mn.ARTIFACT_ID,
        'version': version,
        'repository': mn.REPOSITORY_ID,
        'policy': lock['policy'],
        'kuayueRepository': lock['kuayueRepository'],
        'kuayueRef': lock.get('kuayueRef', ''),
        'kuayueSha': kuayue_sha,
        'latticeRepository': lock['latticeRepository'],
        'latticeRef': lock.get('latticeRef', ''),
        'latticeSha': lattice_sha,
        'files': files,
        'runtimeMods': [
            {'name': name, 'sha256': info['sha256'], 'size': info['size']}
            for name, info in sorted(runtime_mods.items())
        ],
    }
    if 'latticeMaven' in lock:
        manifest['latticeMaven'] = lock['latticeMaven']
    if 'latticeVersion' in plan:
        manifest['latticeVersion'] = plan['latticeVersion']
    if 'nightlyDate' in plan:
        manifest['nightlyDate'] = plan['nightlyDate']
    manifest_path = bundle / 'manifest.json'
    write_json(manifest_path, manifest)
    manifest_bytes = manifest_path.read_bytes()
    checks_all = checks + ['localStagingFixture']
    verification = {
        'schema': SCHEMA,
        'success': True,
        'groupId': mn.GROUP_ID,
        'artifactId': mn.ARTIFACT_ID,
        'version': version,
        'policy': lock['policy'],
        'repository': mn.REPOSITORY_ID,
        'kuayueSha': kuayue_sha,
        'latticeSha': lattice_sha,
        'bundleManifestSha256': mn.sha256_hex(manifest_bytes),
        'checks': checks_all,
        'stagedJarSha256': staging_jar_sha,
        'distributionJarSha256': staging_jar_sha,
        'launchedJarSha256': staging_jar_sha,
        'runtimeModsCount': len(runtime_mods),
        'fixtureExitCode': fixture_result.get('exitCode'),
    }
    if os.environ.get('GITHUB_RUN_ID'):
        verification['runId'] = os.environ.get('GITHUB_RUN_ID')
        verification['runAttempt'] = os.environ.get('GITHUB_RUN_ATTEMPT', '1')
    write_json(bundle / 'verification.json', verification)
    try:
        mn.load_bundle(bundle)
    except mn.PublicationError as error:
        raise StageError(f'Staged bundle failed self-validation: {error}') from error
    output('bundle-manifest-sha256', verification['bundleManifestSha256'])
    output('kuayue-version', version)
    print(f'Staged nightly bundle: {mn.GROUP_ID}:{mn.ARTIFACT_ID}:{version} '
          f'({len(files)} files, {len(runtime_mods)} runtime mods, checks={checks_all})')
    return manifest, verification


def validate_cache_inputs(policy, lattice_version='', lattice_url=''):
    if policy not in mn.POLICIES:
        raise StageError('Unknown lattice policy for cache key')
    mode = 'maven' if policy == 'maven' else 'source'
    if mode == 'maven':
        if not lattice_version or not mn.VERSION_TOKEN_RE.fullmatch(lattice_version):
            raise StageError('Maven cache key requires a valid lattice version')
        if not lattice_url or not lattice_url.startswith('https://') or any(c in lattice_url for c in ' \r\n'):
            raise StageError('Maven cache key requires an HTTPS Lattice repository URL')
    return mode


def collect_cache_files(repo_root):
    repo_root = Path(repo_root)
    if not repo_root.is_dir():
        raise StageError(f'Repository directory does not exist: {repo_root}')
    result = []
    for path in sorted(repo_root.rglob('*')):
        if not path.is_file() or path.is_symlink():
            continue
        relative = path.relative_to(repo_root).as_posix()
        parts = relative.split('/')
        if any(part in ('.git', 'build', '.gradle', 'run', 'runs', 'node_modules', '__pycache__') for part in parts):
            continue
        name = path.name
        relevant = (
            relative.endswith('.gradle')
            or relative.endswith('.gradle.kts')
            or name == 'gradle.properties'
            or relative == 'gradlew'
            or relative.startswith('gradle/wrapper/')
            or relative == '.github/ci/lattice.lock.json'
        )
        if relevant:
            result.append((relative, path))
    return result


def cache_key(args):
    mode = validate_cache_inputs(args.policy, args.lattice_version, args.lattice_url)
    os_name = args.os_name
    arch = args.arch
    if not re.fullmatch(r'[A-Za-z0-9_]+', os_name) or not re.fullmatch(r'[A-Za-z0-9_]+', arch):
        raise StageError('Invalid runner OS or architecture')
    digest = hashlib.sha256()
    digest.update(f'policy={args.policy}\nmode={mode}\n'.encode())
    if mode == 'maven':
        digest.update(f'latticeVersion={args.lattice_version}\nlatticeUrl={args.lattice_url}\n'.encode())
    kuayue_root = Path(args.kuayue_root)
    lattice_root = Path(args.lattice_root)
    if mode == 'source' and not lattice_root.is_dir():
        raise StageError('Source mode cache key requires the Lattice checkout')
    repos = [('kuayue', kuayue_root)]
    if lattice_root.is_dir():
        repos.append(('lattice', lattice_root))
    total_files = 0
    for label, repo_root in repos:
        for relative, path in collect_cache_files(repo_root):
            digest.update(f'{label}:{relative}\0'.encode('utf-8'))
            data = path.read_bytes()
            if not relative.endswith('.jar'):
                data = data.replace(b'\r\n', b'\n')
            digest.update(data)
            digest.update(b'\0')
            total_files += 1
    if total_files == 0:
        raise StageError('No dependency configuration files found for cache key')
    hash_value = digest.hexdigest()
    key = f'kuayue-deps-v1-{os_name}-{arch}-jdk21-{mode}-{hash_value}'
    output('key', key)
    output('mode', mode)
    output('hash', hash_value)
    print(f'Dependency cache key ({total_files} configuration files): {key}')
    return key


def sanitize(value, limit=500):
    if not isinstance(value, str):
        value = str(value)
    cleaned = ''.join(' ' if ord(c) < 0x20 or ord(c) == 0x7f or c == '`' else c for c in value)
    cleaned = re.sub(r'\s+', ' ', cleaned).strip()
    return cleaned[:limit]


def summary(args):
    stage_name = args.stage
    result = args.result
    if not ARTIFACT_NAME_RE.fullmatch(stage_name):
        raise StageError('Invalid summary stage name')
    if not ARTIFACT_NAME_RE.fullmatch(str(result)):
        raise StageError('Invalid summary result')
    lines = ['### KuaYue workflow summary', f'- Stage: `{stage_name}`', f'- Result: `{result}`']
    run_link = ''
    server = os.environ.get('GITHUB_SERVER_URL', '').rstrip('/')
    repository = os.environ.get('GITHUB_REPOSITORY', '')
    run_id = os.environ.get('GITHUB_RUN_ID', '')
    if server.startswith('https://') and REPOSITORY_RE.fullmatch(repository) and re.fullmatch(r'[0-9]+', run_id):
        attempt = os.environ.get('GITHUB_RUN_ATTEMPT', '1')
        link = f'{server}/{repository}/actions/runs/{run_id}'
        if re.fullmatch(r'[0-9]+', attempt) and attempt != '1':
            link += f'/attempts/{attempt}'
        run_link = link
        lines.append(f'- Run: [{repository}#{run_id}]({link})')
    if args.lock:
        path = Path(args.lock)
        if path.is_file():
            try:
                lock = ri.validate_record(json.loads(path.read_text(encoding='utf-8')))
                lines.append(f'- Policy: `{lock["policy"]}`')
                lines.append(f'- KuaYue: `{lock["kuayueRepository"]}` `{lock["kuayueSha"]}` '
                             f'(ref `{sanitize(lock.get("kuayueRef", ""), 120)}`)')
                lines.append(f'- Lattice: `{lock["latticeRepository"]}` ref `{sanitize(lock.get("latticeRef", ""), 120)}` '
                             f'SHA `{lock["latticeSha"]}`')
                if 'latticeMaven' in lock:
                    maven = lock['latticeMaven']
                    lines.append(f'- Lattice Maven: `{maven["groupId"]}:{maven["artifactId"]}:{maven["version"]}` '
                                 f'from {sanitize(maven["repositoryUrl"], 200)}')
            except (OSError, ValueError, ri.ResolveError) as error:
                lines.append(f'- Source lock could not be read for summary: {sanitize(str(error), 200)}')
    if args.manifest:
        manifest_path = Path(args.manifest)
        if manifest_path.is_dir():
            manifest_path = manifest_path / 'manifest.json'
        if manifest_path.is_file():
            try:
                manifest = json.loads(manifest_path.read_text(encoding='utf-8'))
                repository_slug = sanitize(str(manifest.get('repository', '')), 40)
                lines.append(f'- Candidate: `{mn.GROUP_ID}:{mn.ARTIFACT_ID}:{sanitize(str(manifest.get("version", "")), 120)}` '
                             f'(repository slug `{repository_slug}`)')
                lines.append(f'- Source SHAs: KuaYue `{sanitize(str(manifest.get("kuayueSha", "")), 40)}` '
                             f'Lattice `{sanitize(str(manifest.get("latticeSha", "")), 40)}`')
                if repository_slug == 'nightly':
                    lines.append(f'- Public Maven repository: {mn.ALLOWED_READ_BASE}')
            except (OSError, ValueError) as error:
                lines.append(f'- Bundle manifest could not be read for summary: {sanitize(str(error), 200)}')
    if args.receipt:
        receipt_path = Path(args.receipt)
        if receipt_path.is_file():
            try:
                receipt = json.loads(receipt_path.read_text(encoding='utf-8'))
                lines.append(f'- Publication status: `{sanitize(str(receipt.get("status", "unknown")), 60)}`')
                if isinstance(receipt.get('existingCoordinate'), dict):
                    existing = receipt['existingCoordinate']
                    lines.append(f'- Existing coordinate preserved: KuaYue `{sanitize(str(existing.get("kuayueSha", "")), 40)}` '
                                 f'Lattice `{sanitize(str(existing.get("latticeSha", "")), 40)}`')
                if receipt.get('error'):
                    lines.append(f'- Publication error: {sanitize(str(receipt["error"]), 300)}')
            except (OSError, ValueError) as error:
                lines.append(f'- Publication receipt could not be read for summary: {sanitize(str(error), 200)}')
    if args.evidence:
        evidence_path = Path(args.evidence)
        if evidence_path.is_file():
            try:
                evidence = json.loads(evidence_path.read_text(encoding='utf-8'))
                lines.append(f'- Public verification: `{sanitize(str(evidence.get("status", "unknown")), 60)}` '
                             f'(success={evidence.get("success")})')
                if isinstance(evidence.get('fixture'), dict):
                    lines.append(f'- Public fixture exit code: `{sanitize(str(evidence["fixture"].get("exitCode")), 20)}`')
                if evidence.get('error'):
                    lines.append(f'- Public verification error: {sanitize(str(evidence["error"]), 300)}')
            except (OSError, ValueError) as error:
                lines.append(f'- Public evidence could not be read for summary: {sanitize(str(error), 200)}')
    if args.message:
        lines.append(f'- Note: {sanitize(args.message, 500)}')
    artifacts = []
    for item in args.artifact or []:
        if '=' not in item:
            raise StageError('Artifact summary entries must be name=id')
        name, artifact_id = item.split('=', 1)
        if not ARTIFACT_NAME_RE.fullmatch(name) or not re.fullmatch(r'[0-9]+', artifact_id):
            raise StageError('Artifact summary entry is invalid')
        if run_link and REPOSITORY_RE.fullmatch(repository):
            url = f'{run_link}/artifacts/{artifact_id}'
            artifacts.append(f'- Artifact `{name}`: [{artifact_id}]({url})')
        else:
            artifacts.append(f'- Artifact `{name}`: `{artifact_id}`')
    lines.extend(artifacts)
    text = '\n'.join(lines) + '\n'
    sys.stdout.write(text)
    target = args.destination or os.environ.get('GITHUB_STEP_SUMMARY')
    if target:
        try:
            with open(target, 'a', encoding='utf-8') as stream:
                stream.write(text)
        except OSError:
            pass
    return text


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest='command', required=True)
    stage_parser = subparsers.add_parser('stage', help='Create the nightly Maven bundle and verification evidence')
    stage_parser.add_argument('--lock', required=True)
    stage_parser.add_argument('--plan', required=True)
    stage_parser.add_argument('--staging', required=True)
    stage_parser.add_argument('--bundle', required=True)
    stage_parser.add_argument('--root', default=str(ROOT))
    stage_parser.add_argument('--check', action='append', default=[])
    cache_parser = subparsers.add_parser('cache-key', help='Compute the Gradle dependency cache key')
    cache_parser.add_argument('--policy', required=True)
    cache_parser.add_argument('--lattice-version', default='')
    cache_parser.add_argument('--lattice-url', default='')
    cache_parser.add_argument('--kuayue-root', required=True)
    cache_parser.add_argument('--lattice-root', required=True)
    cache_parser.add_argument('--os-name', required=True)
    cache_parser.add_argument('--arch', required=True)
    summary_parser = subparsers.add_parser('summary', help='Write a workflow step summary')
    summary_parser.add_argument('--stage', required=True)
    summary_parser.add_argument('--result', default='unknown')
    summary_parser.add_argument('--destination', default='')
    summary_parser.add_argument('--lock', default='')
    summary_parser.add_argument('--manifest', default='')
    summary_parser.add_argument('--receipt', default='')
    summary_parser.add_argument('--evidence', default='')
    summary_parser.add_argument('--message', default='')
    summary_parser.add_argument('--artifact', action='append', default=[])
    args = parser.parse_args(argv)
    try:
        if args.command == 'stage':
            stage(args)
        elif args.command == 'cache-key':
            cache_key(args)
        else:
            summary(args)
    except (StageError, mn.PublicationError, ri.ResolveError) as error:
        print(f'Pipeline {args.command} failed: {error}', file=sys.stderr)
        return 1
    except Exception as error:  # pragma: no cover - sanitized defensive failure
        print(f'Pipeline {args.command} failed: {type(error).__name__}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
