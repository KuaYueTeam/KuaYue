#!/usr/bin/env python3
"""Restricted nightly Maven publication and public verification for KuaYue.

The write destination is fixed to the verified nightly HTTPS endpoint
(`https://maven.kycraft.cn/maven/nightly/`). Redirects are refused, credentials
are never printed, and public verification runs without credentials in a fresh
Gradle user home through the independent published-mod fixture.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import io
import json
import os
import re
import shutil
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from datetime import datetime, timezone
from pathlib import Path, PurePosixPath

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gradle_retry  # noqa: E402

ALLOWED_WRITE_BASE = 'https://maven.kycraft.cn/maven/nightly/'
ALLOWED_READ_BASE = 'https://maven.kycraft.cn/maven/nightly/'
ALLOWED_NIGHTLY_BASE = ALLOWED_WRITE_BASE
REPOSITORY_ID = 'nightly'
GROUP_ID = 'cn.kycraft.kuayue'
ARTIFACT_ID = 'kuayue'
POLICIES = ('pinned-source', 'default-head', 'maven')
VERSION_RE = re.compile(r'^([0-9]+\.[0-9]+\.[0-9]+)-nightly-([0-9]{8})-([0-9a-f]{12})$')
BUILD_DATE_RE = re.compile(r'^[0-9]{8}$')
SHA_RE = re.compile(r'^[0-9a-f]{40}$')
DIGEST_RE = re.compile(r'^[0-9a-f]{64}$')
REPOSITORY_RE = re.compile(r'^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$')
VERSION_TOKEN_RE = re.compile(r'^[A-Za-z0-9][A-Za-z0-9._+-]*$')
SAFE_PATH_PART_RE = re.compile(r'^[A-Za-z0-9._+-]+$')
CHECKSUM_ALGORITHMS = ('sha256', 'sha1', 'md5')
CHECKSUM_REQUIRED_ALGORITHMS = ('sha256', 'sha1', 'md5')
TRANSIENT_STATUSES = {0, 408, 425, 429, 500, 502, 503, 504, 520, 521, 522, 523, 524}
FINAL_STATUSES = ('published', 'reused', 'already-published-other-lattice')


class PublicationError(RuntimeError):
    def __init__(self, message, status=None):
        super().__init__(message)
        self.status = status


def sha256_hex(data):
    return hashlib.sha256(data).hexdigest()


def file_sha256(path):
    digest = hashlib.sha256()
    with open(path, 'rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
    return digest.hexdigest()


def write_json(path, value):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, sort_keys=True, indent=2) + '\n', encoding='utf-8')


def read_json(path, label='JSON file'):
    path = Path(path)
    if not path.is_file():
        raise PublicationError(f'Required {label} is missing: {path}')
    try:
        return json.loads(path.read_text(encoding='utf-8'))
    except (OSError, json.JSONDecodeError) as error:
        raise PublicationError(f'Invalid {label}: {error}') from error


def output(name, value):
    value = str(value)
    if not re.fullmatch(r'[A-Za-z0-9_.-]+', name) or '\n' in value or '\r' in value:
        raise PublicationError('Invalid workflow output')
    if os.environ.get('GITHUB_OUTPUT'):
        with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as stream:
            stream.write(f'{name}={value}\n')


def normalize_repository_url(url, allowed_base=ALLOWED_NIGHTLY_BASE):
    if not isinstance(url, str) or not url.strip():
        raise PublicationError('A repository URL is required')
    url = url.strip()
    allowed = urllib.parse.urlsplit(allowed_base)
    loopback = allowed.hostname in ('127.0.0.1', 'localhost', '::1')
    if (allowed.scheme != 'https' and not (allowed.scheme == 'http' and loopback)) \
            or not allowed.hostname or allowed.username or allowed.password:
        raise PublicationError('The allowed repository base must be a plain HTTPS URL')
    if allowed.query or allowed.fragment:
        raise PublicationError('The allowed repository base must not contain a query or fragment')
    parsed = urllib.parse.urlsplit(url)
    if parsed.username or parsed.password:
        raise PublicationError('Repository URLs must not contain credentials')
    if parsed.query or parsed.fragment:
        raise PublicationError('Repository URLs must not contain a query or fragment')
    if parsed.scheme != allowed.scheme or parsed.netloc != allowed.netloc:
        raise PublicationError('Repository URL is outside the allowed destination host')
    if parsed.path.rstrip('/') != allowed.path.rstrip('/'):
        raise PublicationError('Repository URL path is not the allowed nightly destination')
    if '..' in parsed.path.split('/'):
        raise PublicationError('Repository URL path is invalid')
    if allowed.path.rstrip('/').rsplit('/', 1)[-1] != REPOSITORY_ID:
        raise PublicationError('Allowed repository base must identify the nightly repository')
    return allowed_base.rstrip('/') + '/'


def validate_relative_path(path):
    if not isinstance(path, str) or not path or path.startswith('/') or '\\' in path or '//' in path:
        raise PublicationError(f'Unsafe repository path: {path!r}')
    parts = path.split('/')
    if any(part in ('', '.', '..') or not SAFE_PATH_PART_RE.fullmatch(part) for part in parts):
        raise PublicationError(f'Unsafe repository path: {path!r}')
    return path


def validate_bundle_path(path):
    if not isinstance(path, str) or not path or path.startswith('/') or '\\' in path:
        raise PublicationError(f'Unsafe bundle path: {path!r}')
    pure = PurePosixPath(path)
    if pure.is_absolute() or any(part in ('', '.', '..') for part in pure.parts):
        raise PublicationError(f'Unsafe bundle path: {path!r}')
    if str(pure) != path:
        raise PublicationError(f'Bundle path is not normalized: {path!r}')
    return path


def validate_sha(value, label):
    if not isinstance(value, str) or not SHA_RE.fullmatch(value):
        raise PublicationError(f'{label} must be a lowercase 40-character Git commit SHA')
    return value


def validate_text(value, label, limit=200):
    if value is None:
        return ''
    if not isinstance(value, str) or any(ord(c) < 0x20 or ord(c) == 0x7f for c in value) or len(value) > limit:
        raise PublicationError(f'{label} is invalid')
    return value.strip()


def version_key(value):
    match = re.fullmatch(r'(\d+)\.(\d+)\.(\d+)(?:-([a-z]+)(?:[.-](.*))?)?', value)
    if not match:
        raise PublicationError('Unsupported version in Maven metadata')
    base = tuple(int(match[i]) for i in (1, 2, 3))
    ranks = {'alpha': 1, 'beta': 2, 'rc': 3, 'release': 4, None: 4, 'nightly': 5, 'internal': 5}
    if match[4] not in ranks:
        raise PublicationError('Unsupported channel in Maven metadata')
    serial = tuple((1, int(v)) if v.isdigit() else (0, v) for v in re.split(r'[.-]', match[5] or ''))
    return base, ranks[match[4]], serial


def validate_build_date(value, label='nightly build date'):
    if not isinstance(value, str) or not BUILD_DATE_RE.fullmatch(value):
        raise PublicationError(f'{label} must be an 8-digit UTC date in YYYYMMDD format')
    try:
        datetime.strptime(value, '%Y%m%d')
    except ValueError as error:
        raise PublicationError(f'{label} must be a valid calendar date') from error
    return value


def is_nightly_version(value):
    if not isinstance(value, str):
        return False
    match = VERSION_RE.fullmatch(value)
    if match is None:
        return False
    try:
        validate_build_date(match.group(2))
    except PublicationError:
        return False
    return True


def artifact_directory(group_id, artifact_id, version):
    return f'{group_id.replace(".", "/")}/{artifact_id}/{version}'


def pretty_relative(path):
    if not isinstance(path, str):
        return '(invalid path)'
    return ''.join(c if 32 <= ord(c) < 127 and c not in '`<>|' else '?' for c in path)[:300]


class NoRedirectHandler(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise PublicationError(f'Maven repository redirected ({code}); refusing to follow', status=code)


class RepositoryClient:
    """Small HTTP client restricted to one verified repository base URL."""

    def __init__(self, base_url, username='', password='', *, allowed_base=ALLOWED_WRITE_BASE,
                 timeout=30, retries=3, backoff=1.0, sleep=time.sleep, opener=None):
        self.base = normalize_repository_url(base_url, allowed_base)
        self.allowed_base = normalize_repository_url(allowed_base, allowed_base)
        self.timeout = timeout
        self.retries = max(1, retries)
        self.backoff = backoff
        self.sleep = sleep
        self.authorization = None
        if username or password:
            if not username or not password:
                raise PublicationError('Both Maven username and password are required')
            self.authorization = 'Basic ' + base64.b64encode(f'{username}:{password}'.encode()).decode()
        self.opener = opener or urllib.request.build_opener(NoRedirectHandler())

    def _url(self, path):
        validate_relative_path(path)
        url = self.base + path
        parsed = urllib.parse.urlsplit(url)
        base = urllib.parse.urlsplit(self.base)
        if parsed.scheme != base.scheme or parsed.netloc != base.netloc or not parsed.path.startswith(base.path):
            raise PublicationError('Constructed Maven URL escaped the allowed destination')
        return url

    def _request(self, method, path, data=None, checksums=False):
        headers = {'User-Agent': 'KuaYue-CI', 'Accept': 'application/octet-stream'}
        if self.authorization:
            headers['Authorization'] = self.authorization
        if method == 'PUT':
            headers['Content-Type'] = 'application/octet-stream'
            headers['X-Generate-Checksums'] = str(bool(checksums)).lower()
        request = urllib.request.Request(self._url(path), data=data, headers=headers, method=method)
        try:
            with self.opener.open(request, timeout=self.timeout) as response:
                return response.status, response.read()
        except PublicationError:
            raise
        except urllib.error.HTTPError as error:
            status = error.code
            try:
                error.read()
            except Exception:
                pass
            finally:
                error.close()
            if status in (301, 302, 303, 307, 308):
                raise PublicationError(f'Maven repository redirected ({status}); refusing to follow', status=status)
            return status, b''
        except (urllib.error.URLError, TimeoutError, OSError):
            return 0, b''

    def get(self, path, *, retries=None, not_found_ok=True):
        attempts = self.retries if retries is None else max(1, retries)
        last_status = 0
        for attempt in range(attempts):
            try:
                status, data = self._request('GET', path)
            except PublicationError:
                raise
            if status == 200:
                return data
            if status == 404 and not_found_ok:
                return None
            last_status = status
            if status in TRANSIENT_STATUSES:
                if attempt + 1 < attempts:
                    if self.backoff:
                        self.sleep(min(self.backoff * (2 ** attempt), 8))
                    continue
                raise PublicationError(f'Maven GET failed after retries ({status or "network"}): {path}', status=status)
            raise PublicationError(f'Maven GET failed (HTTP {status}): {path}', status=status)
        raise PublicationError(f'Maven GET failed ({last_status or "network"}): {path}', status=last_status)

    def put(self, path, data, *, mutable=False, retries=None):
        attempts = self.retries if retries is None else max(1, retries)
        last_status = 0
        for attempt in range(attempts):
            try:
                status, _ = self._request('PUT', path, data=data, checksums=True)
            except PublicationError:
                raise
            if status in (401, 403):
                raise PublicationError(f'Maven PUT rejected (HTTP {status}): {path}', status=status)
            if status in (200, 201, 204):
                stored = self.get(path, retries=min(attempts, 2))
                if stored == data:
                    return 'uploaded'
                last_status = status
            elif status in TRANSIENT_STATUSES:
                # A timeout may arrive after the repository stored the bytes.
                try:
                    stored = self.get(path, retries=min(attempts, 2))
                except PublicationError:
                    stored = None
                if stored == data:
                    return 'uploaded'
                if stored is not None and not mutable:
                    raise PublicationError(f'Existing Maven file differs: {path}')
                last_status = status
            else:
                raise PublicationError(f'Maven PUT failed (HTTP {status}): {path}', status=status)
            if attempt + 1 < attempts:
                if self.backoff:
                    self.sleep(min(self.backoff * (2 ** attempt), 8))
                continue
            raise PublicationError(f'Maven upload was not verified after retries ({last_status or "network"}): {path}',
                                   status=last_status)
        raise PublicationError(f'Maven upload failed: {path}', status=last_status)


def _local(tag):
    return tag.rsplit('}', 1)[-1]


def _child(element, name):
    for child in list(element):
        if _local(child.tag) == name:
            return child
    return None


def _children(element, name):
    return [child for child in list(element) if _local(child.tag) == name]


def parse_pom(data):
    try:
        root = ET.fromstring(data)
    except ET.ParseError as error:
        raise PublicationError('POM is not valid XML') from error
    if _local(root.tag) != 'project':
        raise PublicationError('POM root element is not project')

    def text(name):
        node = _child(root, name)
        return (node.text or '').strip() if node is not None else ''

    properties = {}
    props_node = _child(root, 'properties')
    if props_node is not None:
        for child in list(props_node):
            properties[_local(child.tag)] = (child.text or '').strip()
    return {
        'groupId': text('groupId'),
        'artifactId': text('artifactId'),
        'version': text('version'),
        'properties': properties,
    }


def validate_pom(data, version, kuayue_sha, lattice_sha, expected_lattice_version=None):
    pom = parse_pom(data)
    if pom['groupId'] != GROUP_ID or pom['artifactId'] != ARTIFACT_ID or pom['version'] != version:
        raise PublicationError('POM coordinates do not match the nightly publication plan')
    props = pom['properties']
    expected = {
        'kuayue.channel': 'nightly',
        'kuayue.repository': 'nightly',
        'kuayue.buildId': kuayue_sha,
        'kuayue.sourceSha': kuayue_sha,
        'kuayue.lattice.sourceSha': lattice_sha,
    }
    for key, value in expected.items():
        actual = props.get(key, '')
        if key.endswith('Sha'):
            actual = actual.lower()
        if actual != value:
            raise PublicationError(f'POM property {key} does not match the nightly source lock')
    if expected_lattice_version is not None and props.get('kuayue.lattice.version') != expected_lattice_version:
        raise PublicationError('POM property kuayue.lattice.version does not match the Maven source lock')
    return pom


def validate_jar_manifest(data, version):
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            names = archive.namelist()
            if len(names) != len(set(names)):
                raise PublicationError('Distribution JAR contains duplicate entries')
            if 'META-INF/MANIFEST.MF' not in names:
                raise PublicationError('Distribution JAR has no manifest')
            text = archive.read('META-INF/MANIFEST.MF').decode('utf-8', errors='replace')
    except zipfile.BadZipFile as error:
        raise PublicationError('Distribution JAR is not a valid ZIP archive') from error
    unfolded = []
    for line in text.splitlines():
        if line.startswith(' ') and unfolded:
            unfolded[-1] += line[1:]
        elif line:
            unfolded.append(line)
    headers = {}
    for line in unfolded:
        if ':' in line:
            key, value = line.split(':', 1)
            headers[key.strip()] = value.strip()
    if headers.get('KuaYue-Channel') != 'nightly':
        raise PublicationError('Distribution JAR manifest is missing KuaYue-Channel: nightly')
    if headers.get('KuaYue-Publication-Version') != version:
        raise PublicationError('Distribution JAR manifest version does not match the nightly plan')


def validate_metadata(data, version, require_version=True):
    try:
        root = ET.fromstring(data)
    except ET.ParseError as error:
        raise PublicationError('maven-metadata.xml is not valid XML') from error
    if _local(root.tag) != 'metadata':
        raise PublicationError('maven-metadata.xml root element is not metadata')
    group = _child(root, 'groupId')
    artifact = _child(root, 'artifactId')
    if (group.text or '').strip() != GROUP_ID or (artifact.text or '').strip() != ARTIFACT_ID:
        raise PublicationError('maven-metadata.xml coordinates do not match')
    versioning = _child(root, 'versioning')
    versions = _child(versioning, 'versions') if versioning is not None else None
    entries = []
    if versions is not None:
        entries = [(node.text or '').strip() for node in _children(versions, 'version')]
    if any(not entry or not VERSION_TOKEN_RE.fullmatch(entry) for entry in entries):
        raise PublicationError('maven-metadata.xml contains an invalid version entry')
    if require_version and version not in entries:
        raise PublicationError('maven-metadata.xml does not list the published version')
    return entries


def validate_manifest(manifest):
    if not isinstance(manifest, dict) or manifest.get('schema') != 1:
        raise PublicationError('Unsupported nightly bundle manifest schema')
    if manifest.get('groupId') != GROUP_ID or manifest.get('artifactId') != ARTIFACT_ID:
        raise PublicationError('Nightly bundle manifest has unexpected Maven coordinates')
    version = manifest.get('version')
    match = VERSION_RE.fullmatch(version) if isinstance(version, str) else None
    if match is None:
        raise PublicationError('Nightly bundle manifest has an invalid version')
    validate_build_date(match.group(2), 'manifest version build date')
    kuayue_sha = validate_sha(manifest.get('kuayueSha'), 'manifest kuayueSha')
    lattice_sha = validate_sha(manifest.get('latticeSha'), 'manifest latticeSha')
    if match.group(3) != kuayue_sha[:12]:
        raise PublicationError('Nightly version does not match the KuaYue source SHA')
    if 'nightlyDate' in manifest and manifest['nightlyDate'] != match.group(2):
        raise PublicationError('Nightly manifest build date does not match the version')
    if manifest.get('repository') != REPOSITORY_ID:
        raise PublicationError('Nightly bundle manifest targets an unexpected repository')
    policy = manifest.get('policy')
    if policy not in POLICIES:
        raise PublicationError('Nightly bundle manifest has an invalid policy')
    kuayue_repo = manifest.get('kuayueRepository')
    lattice_repo = manifest.get('latticeRepository')
    if not isinstance(kuayue_repo, str) or not REPOSITORY_RE.fullmatch(kuayue_repo):
        raise PublicationError('Nightly bundle manifest has an invalid KuaYue repository')
    if not isinstance(lattice_repo, str) or not REPOSITORY_RE.fullmatch(lattice_repo):
        raise PublicationError('Nightly bundle manifest has an invalid Lattice repository')
    validate_text(manifest.get('kuayueRef', ''), 'manifest kuayueRef')
    validate_text(manifest.get('latticeRef', ''), 'manifest latticeRef')
    if policy == 'maven':
        maven = manifest.get('latticeMaven')
        if not isinstance(maven, dict) or maven.get('groupId') != 'cn.kycraft.lattice' \
                or maven.get('artifactId') != 'lattice' or not VERSION_TOKEN_RE.fullmatch(str(maven.get('version', ''))) \
                or not str(maven.get('repositoryUrl', '')).startswith('https://'):
            raise PublicationError('Maven bundle manifest has invalid latticeMaven coordinates')
    elif 'latticeMaven' in manifest:
        raise PublicationError('Only maven policy bundles may contain latticeMaven coordinates')
    if 'latticeVersion' in manifest:
        if not isinstance(manifest['latticeVersion'], str) or not VERSION_TOKEN_RE.fullmatch(manifest['latticeVersion']):
            raise PublicationError('Nightly bundle manifest has an invalid latticeVersion')
    files = manifest.get('files')
    if not isinstance(files, dict) or not files:
        raise PublicationError('Nightly bundle manifest has no files')
    artifact_dir = f'maven/{artifact_directory(GROUP_ID, ARTIFACT_ID, version)}'
    expected_maven = {
        f'{artifact_dir}/{ARTIFACT_ID}-{version}.pom',
        f'{artifact_dir}/{ARTIFACT_ID}-{version}.jar',
        f'maven/{GROUP_ID.replace(".", "/")}/{ARTIFACT_ID}/maven-metadata.xml',
    }
    optional_maven = {f'{artifact_dir}/{ARTIFACT_ID}-{version}.module'}
    runtime_names = {}
    for path, meta in files.items():
        validate_bundle_path(path)
        if not isinstance(meta, dict):
            raise PublicationError(f'Invalid manifest entry for {pretty_relative(path)}')
        if not isinstance(meta.get('size'), int) or meta['size'] < 0:
            raise PublicationError(f'Invalid size in manifest for {pretty_relative(path)}')
        if not isinstance(meta.get('sha256'), str) or not DIGEST_RE.fullmatch(meta['sha256']):
            raise PublicationError(f'Invalid checksum in manifest for {pretty_relative(path)}')
        if path.startswith('maven/'):
            if path not in expected_maven and path not in optional_maven:
                raise PublicationError(f'Unexpected Maven path in bundle: {pretty_relative(path)}')
        elif path.startswith('runtime-mods/'):
            name = path[len('runtime-mods/'):]
            if '/' in name or not re.fullmatch(r'[A-Za-z0-9._+-]+\.jar', name):
                raise PublicationError('Invalid runtime mod path in bundle')
            runtime_names[name] = meta['sha256']
        else:
            raise PublicationError(f'Unexpected bundle path: {pretty_relative(path)}')
    if not expected_maven.issubset(files):
        raise PublicationError('Nightly bundle is missing required POM, JAR or metadata files')
    runtime_mods = manifest.get('runtimeMods')
    if not isinstance(runtime_mods, list) or not runtime_mods:
        raise PublicationError('Nightly bundle manifest has no runtime mods')
    listed = {}
    for entry in runtime_mods:
        if not isinstance(entry, dict) or not isinstance(entry.get('name'), str) \
                or not re.fullmatch(r'[A-Za-z0-9._+-]+\.jar', entry['name']):
            raise PublicationError('Nightly bundle runtime mod entry is invalid')
        if entry['name'] in listed:
            raise PublicationError('Nightly bundle has a duplicate runtime mod')
        if entry.get('sha256') != files['runtime-mods/' + entry['name']]['sha256'] \
                or entry.get('size') != files['runtime-mods/' + entry['name']]['size']:
            raise PublicationError('Nightly bundle runtime mod entry does not match its file')
        listed[entry['name']] = entry['sha256']
    if listed != runtime_names:
        raise PublicationError('Nightly bundle runtime mods do not match the manifest files')
    return manifest


def validate_verification(verification, manifest, manifest_sha256):
    if not isinstance(verification, dict) or verification.get('schema') != 1:
        raise PublicationError('Unsupported nightly verification schema')
    if verification.get('success') is not True:
        raise PublicationError('Nightly verification evidence did not succeed')
    if verification.get('bundleManifestSha256') != manifest_sha256:
        raise PublicationError('Verification evidence does not match the bundle manifest')
    for key in ('groupId', 'artifactId', 'version', 'kuayueSha', 'latticeSha', 'policy'):
        if verification.get(key) != manifest.get(key):
            raise PublicationError('Verification evidence does not match the bundle manifest')
    checks = verification.get('checks')
    if not isinstance(checks, list) or not checks or not all(isinstance(c, str) and c for c in checks):
        raise PublicationError('Verification evidence has no recorded checks')
    return verification


def load_bundle(bundle_dir):
    bundle = Path(bundle_dir).resolve()
    if not bundle.is_dir():
        raise PublicationError(f'Nightly bundle directory does not exist: {bundle}')
    manifest_path = bundle / 'manifest.json'
    verification_path = bundle / 'verification.json'
    if not manifest_path.is_file() or manifest_path.is_symlink() or not verification_path.is_file():
        raise PublicationError('Nightly bundle is missing manifest.json or verification.json')
    manifest_bytes = manifest_path.read_bytes()
    verification_bytes = verification_path.read_bytes()
    try:
        manifest = json.loads(manifest_bytes.decode('utf-8'))
        verification = json.loads(verification_bytes.decode('utf-8'))
    except (UnicodeDecodeError, json.JSONDecodeError) as error:
        raise PublicationError('Nightly bundle metadata is not valid JSON') from error
    validate_manifest(manifest)
    manifest_sha256 = sha256_hex(manifest_bytes)
    verification_sha256 = sha256_hex(verification_bytes)
    validate_verification(verification, manifest, manifest_sha256)
    actual = set()
    for path in bundle.rglob('*'):
        if path.is_symlink():
            raise PublicationError('Nightly bundle must not contain symlinks')
        if path.is_file():
            actual.add(path.relative_to(bundle).as_posix())
    expected = set(manifest['files']) | {'manifest.json', 'verification.json'}
    if actual != expected:
        raise PublicationError('Nightly bundle contains unlisted or missing files')
    for name, meta in manifest['files'].items():
        path = bundle / name
        if path.stat().st_size != meta['size'] or file_sha256(path) != meta['sha256']:
            raise PublicationError(f'Nightly bundle checksum mismatch: {pretty_relative(name)}')
    version = manifest['version']
    artifact_dir = f'maven/{artifact_directory(GROUP_ID, ARTIFACT_ID, version)}'
    pom_path = f'{artifact_dir}/{ARTIFACT_ID}-{version}.pom'
    jar_path = f'{artifact_dir}/{ARTIFACT_ID}-{version}.jar'
    metadata_path = f'maven/{GROUP_ID.replace(".", "/")}/{ARTIFACT_ID}/maven-metadata.xml'
    maven_files = {}
    for path in sorted(manifest['files']):
        if path.startswith('maven/'):
            maven_files[path] = (bundle / path).read_bytes()
    validate_pom(maven_files[pom_path], version, manifest['kuayueSha'], manifest['latticeSha'],
                 manifest.get('latticeVersion'))
    validate_jar_manifest(maven_files[jar_path], version)
    validate_metadata(maven_files[metadata_path], version, require_version=True)
    def fixed_order(path):
        if path.endswith('.pom'):
            return (0, path)
        if path.endswith('.jar'):
            return (1, path)
        if path.endswith('.module'):
            return (2, path)
        return (3, path)
    fixed_paths = sorted((p for p in maven_files if p != metadata_path), key=fixed_order)
    for path in fixed_paths:
        if not (path.endswith('.pom') or path.endswith('.jar') or path.endswith('.module')):
            raise PublicationError(f'Unexpected fixed Maven file in bundle: {pretty_relative(path)}')
    return {
        'bundle': bundle,
        'manifest': manifest,
        'manifest_sha256': manifest_sha256,
        'verification': verification,
        'verification_sha256': verification_sha256,
        'maven_files': maven_files,
        'fixed_paths': fixed_paths,
        'pom_path': pom_path,
        'jar_path': jar_path,
        'metadata_path': metadata_path,
        'metadata_bytes': maven_files[metadata_path],
        'runtime_mods_dir': bundle / 'runtime-mods',
    }


def validate_lock_match(lock_path, manifest):
    if not lock_path:
        return
    lock = read_json(lock_path, 'source lock')
    if not isinstance(lock, dict) or lock.get('schema') != 1:
        raise PublicationError('Source lock schema is unsupported')
    if lock.get('policy') != manifest.get('policy'):
        raise PublicationError('Source lock policy does not match the bundle manifest')
    for lock_key, manifest_key in (('kuayueSha', 'kuayueSha'), ('latticeSha', 'latticeSha')):
        value = lock.get(lock_key)
        if not isinstance(value, str) or not SHA_RE.fullmatch(value) or value != manifest.get(manifest_key):
            raise PublicationError('Source lock SHAs do not match the bundle manifest')
    if lock.get('kuayueRepository') != manifest.get('kuayueRepository'):
        raise PublicationError('Source lock KuaYue repository does not match the bundle manifest')
    if lock.get('latticeRepository') != manifest.get('latticeRepository'):
        raise PublicationError('Source lock Lattice repository does not match the bundle manifest')
    if manifest.get('policy') == 'maven' and lock.get('latticeMaven') != manifest.get('latticeMaven'):
        raise PublicationError('Source lock Maven coordinates do not match the bundle manifest')


def receipt_base(bundle_data, repository_url):
    manifest = bundle_data['manifest']
    return {
        'schema': 1,
        'status': 'failed-preflight',
        'groupId': manifest['groupId'],
        'artifactId': manifest['artifactId'],
        'version': manifest['version'],
        'repository': REPOSITORY_ID,
        'repositoryUrl': repository_url,
        'policy': manifest['policy'],
        'kuayueSha': manifest['kuayueSha'],
        'latticeSha': manifest['latticeSha'],
        'bundleManifestSha256': bundle_data['manifest_sha256'],
        'verificationSha256': bundle_data['verification_sha256'],
        'candidate': {
            'coordinate': f"{manifest['groupId']}:{manifest['artifactId']}:{manifest['version']}",
            'mavenBase': repository_url,
        },
        'files': {},
    }


def _safe_write_receipt(path, receipt):
    if path is None:
        return
    write_json(path, receipt)


def _remote_key(path):
    return path[len('maven/'):]


def merge_metadata(existing, template, now=None):
    try:
        incoming = ET.fromstring(template)
    except ET.ParseError as error:
        raise PublicationError('Bundle maven-metadata.xml template is not valid XML') from error
    if _local(incoming.tag) != 'metadata':
        raise PublicationError('Bundle maven-metadata.xml template has an invalid root')
    incoming_group = _child(incoming, 'groupId')
    incoming_artifact = _child(incoming, 'artifactId')
    if incoming_group is None or incoming_artifact is None \
            or (incoming_group.text or '').strip() != GROUP_ID \
            or (incoming_artifact.text or '').strip() != ARTIFACT_ID:
        raise PublicationError('Bundle maven-metadata.xml coordinates do not match')
    incoming_versioning = _child(incoming, 'versioning')
    incoming_versions = _child(incoming_versioning, 'versions') if incoming_versioning is not None else None
    incoming_entries = [(node.text or '').strip() for node in _children(incoming_versions, 'version')] \
        if incoming_versions is not None else []
    if len(incoming_entries) != 1 or not VERSION_TOKEN_RE.fullmatch(incoming_entries[0]):
        raise PublicationError('Bundle maven-metadata.xml template must contain exactly one version')
    target = incoming_entries[0]
    nightly = is_nightly_version(target)
    if existing is None:
        root = incoming
    else:
        try:
            root = ET.fromstring(existing)
        except ET.ParseError as error:
            raise PublicationError('Existing maven-metadata.xml is not valid XML') from error
        if _local(root.tag) != 'metadata':
            raise PublicationError('Existing maven-metadata.xml has an invalid root')
        group = _child(root, 'groupId')
        artifact = _child(root, 'artifactId')
        if group is None or artifact is None or (group.text or '').strip() != GROUP_ID \
                or (artifact.text or '').strip() != ARTIFACT_ID:
            raise PublicationError('Existing maven-metadata.xml coordinates do not match')
        versioning = _child(root, 'versioning')
        if versioning is None:
            raise PublicationError('Existing maven-metadata.xml has no versioning element')
        versions = _child(versioning, 'versions')
        if versions is None:
            versions = ET.SubElement(versioning, 'versions')
        existing_entries = [(node.text or '').strip() for node in _children(versions, 'version')]
        if any(not entry or not VERSION_TOKEN_RE.fullmatch(entry) for entry in existing_entries):
            raise PublicationError('Existing maven-metadata.xml contains invalid versions')
        if target in existing_entries:
            return existing
        for entry in existing_entries:
            version_key(entry)
        version_key(target)
        ET.SubElement(versions, 'version').text = target
        incoming_latest = _child(incoming_versioning, 'latest') if incoming_versioning is not None else None
        if incoming_latest is not None and (incoming_latest.text or '').strip():
            update_version_field(versioning, 'latest', (incoming_latest.text or '').strip(), newest=nightly)
        incoming_release = _child(incoming_versioning, 'release') if incoming_versioning is not None else None
        if incoming_release is not None and (incoming_release.text or '').strip():
            update_version_field(versioning, 'release', (incoming_release.text or '').strip(), newest=nightly)
    versioning = _child(root, 'versioning')
    if versioning is None:
        raise PublicationError('maven-metadata.xml template has no versioning element')
    update_version_field(versioning, 'latest', target, newest=nightly)
    current = _child(versioning, 'lastUpdated')
    timestamp = (now or datetime.now(timezone.utc)).astimezone(timezone.utc).strftime('%Y%m%d%H%M%S')
    if current is None:
        current = ET.SubElement(versioning, 'lastUpdated')
        current.text = timestamp
    else:
        existing_value = (current.text or '').strip()
        current.text = max(existing_value, timestamp) if existing_value else timestamp
    return ET.tostring(root, encoding='utf-8', xml_declaration=True)


def update_version_field(versioning, name, value, *, newest=False):
    node = _child(versioning, name)
    if node is None:
        node = ET.SubElement(versioning, name)
        node.text = value
        return
    current = (node.text or '').strip()
    if not current:
        node.text = value
        return
    if name == 'lastUpdated':
        node.text = max(current, value)
        return
    if newest:
        node.text = value
        return
    try:
        if version_key(value) > version_key(current):
            node.text = value
    except PublicationError:
        node.text = value


def publish(bundle_dir, repository_url, receipt_path, *, lock_path=None, allowed_base=ALLOWED_WRITE_BASE,
            username=None, password=None, client=None, retries=3, backoff=1.0, sleep=time.sleep,
            now=None):
    bundle_data = load_bundle(bundle_dir)
    manifest = bundle_data['manifest']
    if manifest['repository'] != REPOSITORY_ID:
        raise PublicationError('Bundle repository does not match nightly')
    try:
        normalized_base = normalize_repository_url(repository_url, allowed_base)
    except PublicationError as error:
        _safe_write_receipt(receipt_path, {
            'schema': 1, 'status': 'failed-preflight', 'repository': REPOSITORY_ID,
            'error': str(error),
        })
        raise
    receipt = receipt_base(bundle_data, normalized_base)
    _safe_write_receipt(receipt_path, receipt)
    try:
        validate_lock_match(lock_path, manifest)
    except PublicationError as error:
        receipt['status'] = 'failed-preflight'
        receipt['error'] = str(error)
        _safe_write_receipt(receipt_path, receipt)
        raise
    username = os.environ.get('KUAYUE_MAVEN_USERNAME', '') if username is None else username
    password = os.environ.get('KUAYUE_MAVEN_PASSWORD', '') if password is None else password
    if not username or not password:
        receipt['status'] = 'failed-preflight'
        receipt['error'] = 'Required KuaYue Maven credentials are unavailable'
        _safe_write_receipt(receipt_path, receipt)
        raise PublicationError('Required KuaYue Maven credentials are unavailable')
    if client is None:
        client = RepositoryClient(normalized_base, username, password, allowed_base=allowed_base,
                                  retries=retries, backoff=backoff, sleep=sleep)
    else:
        if normalize_repository_url(client.base, allowed_base) != normalized_base:
            receipt['status'] = 'failed-preflight'
            receipt['error'] = 'Client destination does not match the requested repository URL'
            _safe_write_receipt(receipt_path, receipt)
            raise PublicationError('Client destination does not match the requested repository URL')

    fixed_paths = bundle_data['fixed_paths']
    metadata_path = bundle_data['metadata_path']
    maven_files = bundle_data['maven_files']
    expected_hashes = manifest['files']

    remote = {}
    conflicts = []
    attempted_write = False
    try:
        for path in fixed_paths:
            data = maven_files[path]
            existing = client.get(_remote_key(path))
            remote[path] = existing
            if existing is None or sha256_hex(existing) == expected_hashes[path]['sha256']:
                continue
            conflicts.append(path)
        metadata_key = _remote_key(metadata_path)
        remote_metadata = client.get(metadata_key)
        if remote_metadata is not None:
            try:
                validate_metadata(remote_metadata, manifest['version'], require_version=False)
            except PublicationError as error:
                raise PublicationError(f'Existing maven-metadata.xml is invalid: {error}') from error

        if conflicts:
            pom_path = bundle_data['pom_path']
            jar_path = bundle_data['jar_path']
            existing_pom = remote.get(pom_path)
            if existing_pom is None:
                raise PublicationError('Existing remote Maven coordinate has no readable POM provenance')
            existing_pom_info = parse_pom(existing_pom)
            if existing_pom_info['groupId'] != GROUP_ID or existing_pom_info['artifactId'] != ARTIFACT_ID \
                    or existing_pom_info['version'] != manifest['version']:
                raise PublicationError('Existing remote POM coordinates differ from the bundle coordinate')
            props = existing_pom_info['properties']
            existing_kuayue_sha = props.get('kuayue.sourceSha', '').lower()
            existing_lattice_sha = props.get('kuayue.lattice.sourceSha', '').lower()
            if not SHA_RE.fullmatch(existing_kuayue_sha) or not SHA_RE.fullmatch(existing_lattice_sha):
                raise PublicationError('Existing remote Maven coordinate has no usable source provenance')
            if props.get('kuayue.channel') != 'nightly' or props.get('kuayue.repository') != 'nightly':
                raise PublicationError('Existing remote POM does not belong to the nightly repository')
            if existing_kuayue_sha != manifest['kuayueSha']:
                raise PublicationError('Existing remote Maven coordinate belongs to a different KuaYue source SHA')
            if existing_lattice_sha == manifest['latticeSha']:
                raise PublicationError(
                    'Reproducibility conflict: identical KuaYue and Lattice source SHAs produced different bytes for '
                    + ', '.join(pretty_relative(p) for p in conflicts))
            existing_jar = remote.get(jar_path)
            metadata_remote = remote_metadata
            complete = existing_jar is not None and metadata_remote is not None
            if complete:
                try:
                    validate_metadata(metadata_remote, manifest['version'], require_version=True)
                except PublicationError:
                    complete = False
            if not complete:
                raise PublicationError(
                    'Existing Maven coordinate is incomplete or conflicting for another Lattice SHA; '
                    'refusing to overwrite immutable files')
            receipt['status'] = 'already-published-other-lattice'
            receipt['existingCoordinate'] = {
                'version': manifest['version'],
                'kuayueSha': existing_kuayue_sha,
                'latticeSha': existing_lattice_sha,
                'pomSha256': sha256_hex(existing_pom),
                'jarSha256': sha256_hex(existing_jar),
                'metadataSha256': sha256_hex(metadata_remote),
            }
            receipt['conflictingPaths'] = [pretty_relative(p) for p in conflicts]
            for path in fixed_paths:
                existing = remote.get(path)
                receipt['files'][path] = {
                    'sha256': expected_hashes[path]['sha256'],
                    'size': expected_hashes[path]['size'],
                    'action': 'reused-existing-coordinate' if existing is not None and sha256_hex(existing) == expected_hashes[path]['sha256']
                    else 'preserved-existing-coordinate',
                }
            receipt['files'][metadata_path] = {
                'sha256': sha256_hex(metadata_remote),
                'size': len(metadata_remote),
                'action': 'preserved-existing-coordinate',
            }
            _safe_write_receipt(receipt_path, receipt)
            print(f'Existing coordinate {manifest["version"]} already contains KuaYue {existing_kuayue_sha} '
                  f'with Lattice {existing_lattice_sha}; preserved it and kept the new candidate bundle')
            output('status', receipt['status'])
            return receipt

        receipt['status'] = 'in-progress'
        _safe_write_receipt(receipt_path, receipt)
        uploaded_any = False
        for path in fixed_paths:
            data = maven_files[path]
            expected = expected_hashes[path]
            existing = remote.get(path)
            if existing is not None and sha256_hex(existing) == expected['sha256']:
                receipt['files'][path] = {'sha256': expected['sha256'], 'size': expected['size'], 'action': 'reused'}
                _safe_write_receipt(receipt_path, receipt)
                continue
            attempted_write = True
            try:
                action = client.put(_remote_key(path), data, mutable=False)
            except PublicationError as error:
                receipt['files'][path] = {'sha256': expected['sha256'], 'size': expected['size'], 'action': 'failed'}
                receipt['status'] = 'failed-partial'
                receipt['error'] = f'Failed to upload {pretty_relative(path)}: {error}'
                _safe_write_receipt(receipt_path, receipt)
                raise
            receipt['files'][path] = {'sha256': expected['sha256'], 'size': expected['size'], 'action': action}
            if action == 'uploaded':
                uploaded_any = True
            _safe_write_receipt(receipt_path, receipt)

        existing_metadata = remote_metadata
        merged = merge_metadata(existing_metadata, bundle_data['metadata_bytes'], now=now)
        if existing_metadata is not None and merged == existing_metadata:
            meta_action = 'reused'
            receipt['metadata'] = {
                'path': metadata_path,
                'sha256': sha256_hex(merged),
                'size': len(merged),
                'action': 'reused',
            }
        else:
            attempted_write = True
            try:
                meta_action = client.put(metadata_key, merged, mutable=True)
            except PublicationError as error:
                receipt['metadata'] = {
                    'path': metadata_path,
                    'sha256': sha256_hex(merged),
                    'size': len(merged),
                    'action': 'failed',
                }
                receipt['status'] = 'failed-partial'
                receipt['error'] = f'Failed to update maven-metadata.xml: {error}'
                _safe_write_receipt(receipt_path, receipt)
                raise
            if meta_action == 'uploaded':
                uploaded_any = True
            receipt['metadata'] = {
                'path': metadata_path,
                'sha256': sha256_hex(merged),
                'size': len(merged),
                'action': meta_action,
            }
        receipt['status'] = 'published' if uploaded_any else 'reused'
        _safe_write_receipt(receipt_path, receipt)
        print(f'Publication {receipt["status"]}: {manifest["groupId"]}:{manifest["artifactId"]}:{manifest["version"]} '
              f'to {normalized_base}')
        output('status', receipt['status'])
        return receipt
    except PublicationError as error:
        if receipt.get('status') not in ('already-published-other-lattice',):
            if receipt.get('status') != 'failed-partial':
                receipt['status'] = 'failed-partial' if attempted_write else 'failed-preflight'
            receipt.setdefault('error', str(error))
            _safe_write_receipt(receipt_path, receipt)
        raise


def fetch_public(client, key, *, attempts=4, allow_not_found=False, sleep=time.sleep, backoff=0.25):
    last_error = None
    for attempt in range(max(1, attempts)):
        try:
            data = client.get(key, retries=1)
        except PublicationError as error:
            status = error.status
            if status in (401, 403):
                raise
            if status in TRANSIENT_STATUSES or status is None:
                last_error = error
                if attempt + 1 < attempts:
                    if backoff:
                        sleep(min(backoff * (2 ** attempt), 4))
                    continue
                raise
            raise
        if data is not None:
            return data
        last_error = None
        if attempt + 1 < attempts:
            if backoff:
                sleep(min(backoff * (2 ** attempt), 4))
            continue
        if allow_not_found:
            return None
        raise PublicationError(f'Public Maven file is missing: {key}', status=404)
    if allow_not_found:
        return None
    if isinstance(last_error, PublicationError):
        raise last_error
    raise PublicationError(f'Public Maven read failed: {key}')


def parse_checksum_sidecar(data, algorithm):
    try:
        text = data.decode('ascii', errors='strict').strip()
    except UnicodeDecodeError as error:
        raise PublicationError(f'Checksum sidecar is not ASCII: .{algorithm}') from error
    token = text.split()[0].lower() if text else ''
    if not re.fullmatch(rf'[0-9a-f]{{{hashlib.new(algorithm).digest_size * 2}}}', token):
        raise PublicationError(f'Checksum sidecar is malformed: .{algorithm}')
    return token


def default_fixture_runner(root, fixture_dir, repository_url, version, runtime_mods_dir,
                           gradle_user_home, *, env_remove=('KUAYUE_MAVEN_USERNAME', 'KUAYUE_MAVEN_PASSWORD',
                                                             'GITHUB_TOKEN'), timeout=1200):
    root = Path(root).resolve()
    fixture_dir = Path(fixture_dir).resolve()
    runtime_mods_dir = Path(runtime_mods_dir).resolve()
    gradle_user_home = Path(gradle_user_home).resolve()
    if not fixture_dir.is_dir():
        raise PublicationError(f'Independent fixture directory is missing: {fixture_dir}')
    if not runtime_mods_dir.is_dir():
        raise PublicationError(f'Runtime mods directory is missing: {runtime_mods_dir}')
    if gradle_user_home.exists():
        shutil.rmtree(gradle_user_home)
    gradle_user_home.mkdir(parents=True, exist_ok=True)
    gradlew = root / 'gradlew'
    if not gradlew.is_file():
        raise PublicationError(f'Gradle wrapper is missing: {gradlew}')
    mirror_file = root / '.github/ci/maven-mirror.gradle'
    args = ['bash', str(gradlew)]
    if mirror_file.is_file():
        args += ['--init-script', str(mirror_file.resolve())]
    args += [
        '-p', str(fixture_dir), '--no-daemon', '--refresh-dependencies',
        'resolveKuayue', 'publishedModSmoke',
        f'-PkuayueVersion={version}',
        f'-PkuayueRepositoryUrl={repository_url}',
        f'-PkuayueRuntimeModsDir={runtime_mods_dir}',
    ]
    env = dict(os.environ)
    for name in env_remove:
        env.pop(name, None)
    env['GRADLE_USER_HOME'] = str(gradle_user_home)
    env['GRADLE_OPTS'] = '-Dorg.gradle.jvmargs=-Xmx2g'
    result = gradle_retry.run_with_retries(args, cwd=root, timeout=timeout, env=env, stream=False)
    output = result.get('output', '')
    return {
        'command': args,
        'exitCode': result.get('returnCode', 1),
        'stdoutTail': output[-4000:],
        'stderrTail': '',
        'output': output,
        'attempts': result.get('attempts', 1),
        'timedOut': bool(result.get('timedOut', False)),
    }


def default_fixture_dir(root):
    return Path(root) / '.github/ci/fixtures/published-mod'


def verify_public(bundle_dir, repository_url, receipt_path, *, destination=None,
                  allowed_base=ALLOWED_READ_BASE, client=None, fixture_runner=None,
                  root=None, gradle_user_home=None, sleep=time.sleep, backoff=0.25,
                  retries=3):
    bundle_data = load_bundle(bundle_dir)
    manifest = bundle_data['manifest']
    normalized_base = normalize_repository_url(repository_url, allowed_base)
    evidence = {
        'schema': 1,
        'success': False,
        'status': 'in-progress',
        'groupId': manifest['groupId'],
        'artifactId': manifest['artifactId'],
        'version': manifest['version'],
        'repository': REPOSITORY_ID,
        'repositoryUrl': normalized_base,
        'kuayueSha': manifest['kuayueSha'],
        'latticeSha': manifest['latticeSha'],
        'manifestSha256': bundle_data['manifest_sha256'],
    }

    def finish():
        if destination:
            write_json(destination, evidence)

    try:
        receipt = read_json(receipt_path, 'publication receipt')
        if not isinstance(receipt, dict) or receipt.get('schema') != 1:
            raise PublicationError('Publication receipt schema is unsupported')
        if receipt.get('status') not in ('published', 'reused'):
            raise PublicationError('Publication receipt is not complete for public verification')
        for key in ('groupId', 'artifactId', 'version', 'kuayueSha', 'latticeSha'):
            if receipt.get(key) != manifest.get(key):
                raise PublicationError('Publication receipt does not match the nightly bundle')
        if receipt.get('bundleManifestSha256') != bundle_data['manifest_sha256']:
            raise PublicationError('Publication receipt does not match the nightly bundle')
        if receipt.get('repository') != REPOSITORY_ID or receipt.get('repositoryUrl') != normalized_base:
            raise PublicationError('Publication receipt repository does not match the public destination')
        if client is None:
            client = RepositoryClient(normalized_base, '', '', allowed_base=allowed_base,
                                      retries=retries, backoff=backoff, sleep=sleep)
        elif client.authorization is not None:
            raise PublicationError('Public verification must not use repository credentials')

        checked_files = {}
        remote_data = {}
        for path in bundle_data['fixed_paths']:
            data = fetch_public(client, _remote_key(path), attempts=5, sleep=sleep, backoff=backoff)
            expected = manifest['files'][path]
            if len(data) != expected['size'] or sha256_hex(data) != expected['sha256']:
                raise PublicationError(f'Public Maven file differs from the verified bundle: {pretty_relative(path)}')
            remote_data[path] = data
            checked_files[path] = {'sha256': expected['sha256'], 'size': expected['size']}
        metadata_data = fetch_public(client, _remote_key(bundle_data['metadata_path']), attempts=5,
                                     sleep=sleep, backoff=backoff)
        versions = validate_metadata(metadata_data, manifest['version'], require_version=True)
        remote_data[bundle_data['metadata_path']] = metadata_data
        checked_files[bundle_data['metadata_path']] = {
            'sha256': sha256_hex(metadata_data),
            'size': len(metadata_data),
            'versions': versions,
        }

        checksums = {}
        for path in bundle_data['fixed_paths']:
            key = _remote_key(path)
            data = remote_data[path]
            found = {}
            for algorithm in CHECKSUM_ALGORITHMS:
                sidecar = fetch_public(client, f'{key}.{algorithm}', attempts=2, allow_not_found=True,
                                       sleep=sleep, backoff=backoff)
                if sidecar is None:
                    continue
                expected = parse_checksum_sidecar(sidecar, algorithm)
                actual = hashlib.new(algorithm, data).hexdigest()
                if expected != actual:
                    raise PublicationError(
                        f'Public checksum mismatch for {pretty_relative(path)} (.{algorithm})')
                found[algorithm] = expected
            if not any(algorithm in found for algorithm in CHECKSUM_REQUIRED_ALGORITHMS):
                raise PublicationError(f'Public repository provides no checksum for {pretty_relative(path)}')
            checksums[path] = found
        metadata_checksums = {}
        for algorithm in CHECKSUM_ALGORITHMS:
            sidecar = fetch_public(client, f'{_remote_key(bundle_data["metadata_path"])}.{algorithm}',
                                   attempts=2, allow_not_found=True, sleep=sleep, backoff=backoff)
            if sidecar is None:
                continue
            expected = parse_checksum_sidecar(sidecar, algorithm)
            actual = hashlib.new(algorithm, metadata_data).hexdigest()
            if expected != actual:
                raise PublicationError(f'Public maven-metadata.xml checksum mismatch (.{algorithm})')
            metadata_checksums[algorithm] = expected
        evidence['files'] = checked_files
        evidence['checksums'] = checksums
        evidence['metadataChecksums'] = metadata_checksums

        fixture_root = (Path(root) if root else Path(__file__).resolve().parents[2]).resolve()
        fixture_dir = default_fixture_dir(fixture_root).resolve()
        runtime_mods_dir = Path(bundle_data['runtime_mods_dir']).resolve()
        if not runtime_mods_dir.is_dir():
            raise PublicationError(f'Nightly bundle has no runtime-mods directory: {runtime_mods_dir}')
        if gradle_user_home is None:
            temp_root = os.environ.get('RUNNER_TEMP') or tempfile.gettempdir()
            gradle_user_home = Path(temp_root) / f'kuayue-public-fixture-gradle-{os.getpid()}'
        gradle_user_home = Path(gradle_user_home).resolve()
        runner = fixture_runner or default_fixture_runner
        fixture_result = runner(fixture_root, fixture_dir, normalized_base, manifest['version'],
                                runtime_mods_dir, gradle_user_home)
        if not isinstance(fixture_result, dict) or fixture_result.get('exitCode') != 0:
            tail = ''
            if isinstance(fixture_result, dict):
                tail = (fixture_result.get('stderrTail') or fixture_result.get('stdoutTail') or '')[-1000:]
            evidence['fixture'] = {
                'exitCode': fixture_result.get('exitCode') if isinstance(fixture_result, dict) else None,
                'command': fixture_result.get('command') if isinstance(fixture_result, dict) else None,
                'stderrTail': tail,
                'attempts': fixture_result.get('attempts') if isinstance(fixture_result, dict) else None,
                'timedOut': bool(fixture_result.get('timedOut')) if isinstance(fixture_result, dict) else False,
            }
            raise PublicationError('Independent public consumer fixture failed to start cleanly')
        evidence['fixture'] = {
            'exitCode': fixture_result.get('exitCode'),
            'command': fixture_result.get('command'),
            'gradleUserHome': str(gradle_user_home),
            'attempts': fixture_result.get('attempts'),
            'timedOut': bool(fixture_result.get('timedOut', False)),
        }
        evidence['success'] = True
        evidence['status'] = 'verified'
        print(f'Public verification succeeded for {manifest["groupId"]}:{manifest["artifactId"]}:{manifest["version"]}')
        return evidence
    except Exception as error:
        evidence['success'] = False
        evidence['status'] = 'failed'
        evidence['error'] = str(error) if isinstance(error, PublicationError) else type(error).__name__
        raise
    finally:
        finish()


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest='command', required=True)
    publish_parser = subparsers.add_parser('publish', help='Publish a verified nightly bundle')
    publish_parser.add_argument('--bundle', required=True)
    publish_parser.add_argument('--repository-url', required=True)
    publish_parser.add_argument('--receipt', required=True)
    publish_parser.add_argument('--lock', default='')
    verify_parser = subparsers.add_parser('verify-public', help='Verify public Maven bytes and clean startup')
    verify_parser.add_argument('--bundle', required=True)
    verify_parser.add_argument('--repository-url', required=True)
    verify_parser.add_argument('--receipt', required=True)
    verify_parser.add_argument('--destination', default='')
    args = parser.parse_args(argv)
    try:
        if args.command == 'publish':
            publish(args.bundle, args.repository_url, args.receipt, lock_path=args.lock or None)
        else:
            verify_public(args.bundle, args.repository_url, args.receipt,
                          destination=args.destination or None)
    except PublicationError as error:
        if args.command == 'publish' and not Path(args.receipt).exists():
            try:
                _safe_write_receipt(args.receipt, {
                    'schema': 1, 'status': 'failed-preflight', 'repository': REPOSITORY_ID,
                    'error': str(error),
                })
            except OSError:
                pass
        print(f'{"Nightly publication" if args.command == "publish" else "Public verification"} failed: {error}',
              file=sys.stderr)
        return 1
    except Exception as error:  # pragma: no cover - sanitized defensive failure
        print(f'{"Nightly publication" if args.command == "publish" else "Public verification"} failed: '
              f'{type(error).__name__}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
