#!/usr/bin/env python3
"""Resolve and freeze KuaYue/Lattice source inputs for CI and nightly runs.

The lock artifact is the single source of truth for both repository revisions.
It is created once per workflow run (`source-lock-<run_id>`) and restored and
validated on reruns instead of resolving the upstream default branch again.

Because upload-artifact v4 clears the run's artifacts when a new attempt starts,
reruns also accept a workflow cache copy of the lock (`--frozen-lock`) and
restore and validate it instead of resolving a new upstream HEAD. Deterministic
policies (`pinned-source`, `maven`) may resolve again on a rerun when no cached
lock exists; `default-head` still fails without a frozen lock.
"""
from __future__ import annotations

import argparse
import io
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from datetime import datetime
from pathlib import Path

SCHEMA = 1
ROOT = Path(__file__).resolve().parents[2]
DEFAULT_LOCK_FILE = Path(__file__).resolve().parent / 'lattice.lock.json'
LATTICE_REPOSITORY = 'LatticeTeam/Lattice'
KUAYUE_REPOSITORY = 'KuaYueTeam/KuaYue'
DEFAULT_API_URL = 'https://api.github.com'
POLICIES = ('pinned-source', 'default-head', 'maven')
SHA_INPUT_RE = re.compile(r'^[0-9a-fA-F]{40}$')
SHA_RE = re.compile(r'^[0-9a-f]{40}$')
REPOSITORY_RE = re.compile(r'^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$')
VERSION_RE = re.compile(r'^[A-Za-z0-9][A-Za-z0-9._+-]*$')
NIGHTLY_VERSION_RE = re.compile(r'^([0-9]+\.[0-9]+\.[0-9]+)-(?:nightly|internal)-([0-9]{8})-([0-9a-f]{12})$')
NIGHTLY_CHANNEL_PREFIX_RE = re.compile(r'^[0-9]+\.[0-9]+\.[0-9]+-(?:nightly|internal)(?:$|[-.].*)')
LOCK_ARTIFACT_MAX_BYTES = 1024 * 1024


class ResolveError(RuntimeError):
    """Explicit input resolution failure; never falls back silently."""


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ResolveError(f'GitHub API redirect ({code}) refused; credentials were not forwarded')


class ArtifactRedirect(urllib.request.HTTPRedirectHandler):
    """Follow GitHub artifact storage redirects without forwarding Authorization cross-host."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        original = urllib.parse.urlparse(req.full_url)
        target = urllib.parse.urlparse(newurl)
        same_test_origin = original.scheme == 'http' and target.scheme == 'http' and target.netloc == original.netloc
        if target.scheme != 'https' and not same_test_origin:
            raise ResolveError('Artifact download redirected to an unsupported URL')
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected is not None and target.netloc != original.netloc:
            redirected.remove_header('Authorization')
        return redirected


def validate_sha(value, label):
    if not isinstance(value, str) or not SHA_INPUT_RE.fullmatch(value.strip()):
        raise ResolveError(f'{label} must be a full 40-character hexadecimal Git commit SHA')
    return value.strip().lower()


def validate_repository(value, label):
    if not isinstance(value, str) or not REPOSITORY_RE.fullmatch(value):
        raise ResolveError(f'{label} must be an owner/repository pair')
    return value


def validate_text(value, label, limit=200):
    if value is None:
        return ''
    if not isinstance(value, str):
        raise ResolveError(f'{label} must be a string')
    if any(ord(char) < 0x20 or ord(char) == 0x7f for char in value):
        raise ResolveError(f'{label} contains control characters')
    if len(value) > limit:
        raise ResolveError(f'{label} is too long')
    return value.strip()


def validate_version(value, label='latticeVersion'):
    if not isinstance(value, str) or not VERSION_RE.fullmatch(value.strip()):
        raise ResolveError(f'{label} must be a valid Maven version token')
    value = value.strip()
    if NIGHTLY_CHANNEL_PREFIX_RE.fullmatch(value):
        match = NIGHTLY_VERSION_RE.fullmatch(value)
        if match is None:
            raise ResolveError(f'{label} must use the YYYYMMDD-<sha12> nightly/internal version format')
        try:
            datetime.strptime(match.group(2), '%Y%m%d')
        except ValueError as error:
            raise ResolveError(f'{label} contains an invalid UTC build date') from error
    return value


def validate_maven_url(value, label='latticeMavenUrl'):
    if not isinstance(value, str) or not value.strip():
        raise ResolveError(f'{label} is required for the maven policy')
    value = value.strip()
    try:
        parsed = urllib.parse.urlparse(value)
    except ValueError as error:
        raise ResolveError(f'{label} is not a valid URL') from error
    if parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.password:
        raise ResolveError(f'{label} must be an HTTPS repository URL without credentials')
    if parsed.query or parsed.fragment:
        raise ResolveError(f'{label} must not contain a query or fragment')
    return value


def write_json(path, value):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, sort_keys=True, indent=2) + '\n', encoding='utf-8')


def read_json(path, label='JSON file'):
    path = Path(path)
    if not path.is_file():
        raise ResolveError(f'Required {label} is missing: {path}')
    try:
        return json.loads(path.read_text(encoding='utf-8'))
    except (OSError, json.JSONDecodeError) as error:
        raise ResolveError(f'Invalid {label}: {error}') from error


def load_lattice_lock(path=DEFAULT_LOCK_FILE):
    lock = read_json(path, 'Lattice source lock')
    if not isinstance(lock, dict):
        raise ResolveError('Lattice source lock must be a JSON object')
    repository = validate_repository(lock.get('repository'), 'lattice.lock repository')
    if repository != LATTICE_REPOSITORY:
        raise ResolveError(f'Lattice source lock repository must be {LATTICE_REPOSITORY}')
    sha = validate_sha(lock.get('sha'), 'lattice.lock sha')
    ref = validate_text(lock.get('ref', ''), 'lattice.lock ref')
    return {'repository': repository, 'sha': sha, 'ref': ref}


def github_headers(token):
    headers = {
        'User-Agent': 'KuaYue-CI',
        'Accept': 'application/vnd.github+json',
        'X-GitHub-Api-Version': '2022-11-28',
    }
    if token:
        headers['Authorization'] = f'Bearer {token}'
    return headers


def request_bytes(url, token, *, opener=None, retries=3, sleep=time.sleep, backoff=1.0,
                  accept='application/vnd.github+json'):
    if not url.startswith('https://') and not url.startswith('http://127.0.0.1'):
        raise ResolveError('Refusing a non-HTTPS GitHub API URL')
    headers = github_headers(token)
    if accept:
        headers['Accept'] = accept
    last_error = 'unknown error'
    for attempt in range(retries):
        request = urllib.request.Request(url, headers=headers, method='GET')
        try:
            active_opener = opener or urllib.request.build_opener(NoRedirect())
            with active_opener.open(request, timeout=30) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            status = error.code
            try:
                error.read()
            except Exception:
                pass
            finally:
                error.close()
            if status in (301, 302, 303, 307, 308):
                raise ResolveError(f'GitHub API redirect ({status}) refused')
            if status in (429, 500, 502, 503, 504):
                last_error = f'HTTP {status}'
                if attempt + 1 < retries:
                    sleep(backoff * (2 ** attempt))
                    continue
                raise ResolveError(f'GitHub API request failed after retries ({last_error})')
            raise ResolveError(f'GitHub API request failed with HTTP {status}')
        except (urllib.error.URLError, TimeoutError, OSError) as error:
            last_error = type(error).__name__
            if attempt + 1 < retries:
                sleep(backoff * (2 ** attempt))
                continue
            raise ResolveError(f'GitHub API request failed after retries ({last_error})') from error
    raise ResolveError(f'GitHub API request failed after retries ({last_error})')


def github_get_json(url, token='', *, opener=None, retries=3, sleep=time.sleep, backoff=1.0):
    body = request_bytes(url, token, opener=opener, retries=retries, sleep=sleep, backoff=backoff)
    try:
        return json.loads(body.decode('utf-8'))
    except (UnicodeDecodeError, json.JSONDecodeError) as error:
        raise ResolveError(f'GitHub API returned invalid JSON for {url}') from error


def resolve_default_head(api_base=DEFAULT_API_URL, token='', *, diagnostic_lattice_sha='',
                         opener=None, retries=3, sleep=time.sleep, backoff=1.0):
    api_base = api_base.rstrip('/')
    if diagnostic_lattice_sha:
        sha = validate_sha(diagnostic_lattice_sha, 'diagnostic lattice-sha')
        return {
            'latticeRepository': LATTICE_REPOSITORY,
            'latticeRef': 'diagnostic-sha',
            'latticeSha': sha,
            'requestedRef': 'diagnostic-sha',
            'latticeDefaultBranch': '',
        }
    repository = github_get_json(f'{api_base}/repos/{LATTICE_REPOSITORY}', token,
                                 opener=opener, retries=retries, sleep=sleep, backoff=backoff)
    if not isinstance(repository, dict):
        raise ResolveError('Lattice repository metadata is not a JSON object')
    branch = repository.get('default_branch')
    if not isinstance(branch, str) or not branch.strip():
        raise ResolveError('Lattice repository metadata has no default_branch')
    branch = branch.strip()
    if any(ord(char) < 0x20 or ord(char) == 0x7f for char in branch) or '..' in branch or len(branch) > 200:
        raise ResolveError('Lattice default_branch is not a safe branch name')
    encoded = urllib.parse.quote(branch, safe='/')
    reference = github_get_json(f'{api_base}/repos/{LATTICE_REPOSITORY}/git/ref/heads/{encoded}', token,
                                opener=opener, retries=retries, sleep=sleep, backoff=backoff)
    if not isinstance(reference, dict):
        raise ResolveError('Lattice default ref response is not a JSON object')
    target = reference.get('object')
    if not isinstance(target, dict):
        raise ResolveError('Lattice default ref response has no object')
    if target.get('type') not in (None, 'commit'):
        raise ResolveError('Lattice default branch ref does not point to a commit')
    try:
        sha = validate_sha(target.get('sha'), 'Lattice default branch HEAD sha')
    except ResolveError as error:
        raise ResolveError('Lattice default branch HEAD SHA is invalid or missing') from error
    return {
        'latticeRepository': LATTICE_REPOSITORY,
        'latticeRef': f'refs/heads/{branch}',
        'latticeSha': sha,
        'requestedRef': f'refs/heads/{branch}',
        'latticeDefaultBranch': branch,
    }


def resolve_maven(lattice_sha, lattice_version, lattice_maven_url):
    return {
        'latticeRepository': LATTICE_REPOSITORY,
        'latticeRef': 'maven',
        'latticeSha': validate_sha(lattice_sha, 'lattice-sha'),
        'requestedRef': 'maven',
        'latticeMaven': {
            'groupId': 'cn.kycraft.lattice',
            'artifactId': 'lattice',
            'version': validate_version(lattice_version),
            'repositoryUrl': validate_maven_url(lattice_maven_url),
        },
    }


def build_record(policy, kuayue_repository, kuayue_ref, kuayue_sha, resolved):
    record = {
        'schema': SCHEMA,
        'policy': policy,
        'kuayueRepository': validate_repository(kuayue_repository, 'kuayueRepository'),
        'kuayueRef': validate_text(kuayue_ref, 'kuayueRef'),
        'kuayueSha': validate_sha(kuayue_sha, 'kuayue-sha'),
        'latticeRepository': validate_repository(resolved['latticeRepository'], 'latticeRepository'),
        'latticeRef': validate_text(resolved['latticeRef'], 'latticeRef'),
        'latticeSha': validate_sha(resolved['latticeSha'], 'latticeSha'),
    }
    if 'latticeMaven' in resolved:
        maven = resolved['latticeMaven']
        record['latticeMaven'] = {
            'groupId': validate_text(maven.get('groupId'), 'latticeMaven.groupId'),
            'artifactId': validate_text(maven.get('artifactId'), 'latticeMaven.artifactId'),
            'version': validate_version(maven.get('version'), 'latticeMaven.version'),
            'repositoryUrl': validate_maven_url(maven.get('repositoryUrl'), 'latticeMaven.repositoryUrl'),
        }
    if record['latticeRepository'] != LATTICE_REPOSITORY:
        raise ResolveError(f'Unsupported Lattice repository: {record["latticeRepository"]}')
    return record


def validate_record(record):
    if not isinstance(record, dict):
        raise ResolveError('Source lock must be a JSON object')
    if record.get('schema') != SCHEMA:
        raise ResolveError('Unsupported source-lock schema')
    policy = record.get('policy')
    if policy not in POLICIES:
        raise ResolveError('Unsupported source-lock policy')
    normalized = {
        'schema': SCHEMA,
        'policy': policy,
        'kuayueRepository': validate_repository(record.get('kuayueRepository'), 'kuayueRepository'),
        'kuayueRef': validate_text(record.get('kuayueRef', ''), 'kuayueRef'),
        'kuayueSha': validate_sha(record.get('kuayueSha'), 'kuayueSha'),
        'latticeRepository': validate_repository(record.get('latticeRepository'), 'latticeRepository'),
        'latticeRef': validate_text(record.get('latticeRef', ''), 'latticeRef'),
        'latticeSha': validate_sha(record.get('latticeSha'), 'latticeSha'),
    }
    if normalized['latticeRepository'] != LATTICE_REPOSITORY:
        raise ResolveError(f'Unsupported Lattice repository in source lock: {normalized["latticeRepository"]}')
    if policy == 'maven':
        maven = record.get('latticeMaven')
        if not isinstance(maven, dict):
            raise ResolveError('Maven source lock is missing latticeMaven coordinates')
        normalized['latticeMaven'] = {
            'groupId': validate_text(maven.get('groupId'), 'latticeMaven.groupId'),
            'artifactId': validate_text(maven.get('artifactId'), 'latticeMaven.artifactId'),
            'version': validate_version(maven.get('version'), 'latticeMaven.version'),
            'repositoryUrl': validate_maven_url(maven.get('repositoryUrl'), 'latticeMaven.repositoryUrl'),
        }
        if normalized['latticeMaven']['groupId'] != 'cn.kycraft.lattice' \
                or normalized['latticeMaven']['artifactId'] != 'lattice':
            raise ResolveError('Maven source lock must use cn.kycraft.lattice:lattice')
    elif 'latticeMaven' in record:
        raise ResolveError('Only maven policy locks may contain latticeMaven coordinates')
    return normalized


def validate_restored_record(record, *, kuayue_sha, policy, kuayue_repository, kuayue_ref='',
                             lock_file_sha='', diagnostic_lattice_sha='',
                             lattice_sha='', lattice_version='', lattice_maven_url=''):
    record = validate_record(record)
    if record['policy'] != policy:
        raise ResolveError('Existing source lock uses a different lattice policy')
    if record['kuayueSha'] != kuayue_sha:
        raise ResolveError('Existing source lock belongs to a different KuaYue SHA')
    if record['kuayueRepository'] != kuayue_repository:
        raise ResolveError('Existing source lock belongs to a different KuaYue repository')
    if kuayue_ref and record['kuayueRef'] != kuayue_ref:
        raise ResolveError('Existing source lock belongs to a different KuaYue ref')
    if policy == 'pinned-source':
        if lock_file_sha and record['latticeSha'] != lock_file_sha:
            raise ResolveError('Existing source lock does not match the current pinned Lattice lock')
    elif policy == 'default-head':
        if diagnostic_lattice_sha:
            if record['latticeSha'] != diagnostic_lattice_sha:
                raise ResolveError('Existing source lock does not match the diagnostic lattice-sha')
    elif policy == 'maven':
        requested = resolve_maven(lattice_sha, lattice_version, lattice_maven_url)['latticeMaven']
        if record.get('latticeMaven') != requested or record['latticeSha'] != validate_sha(lattice_sha, 'lattice-sha'):
            raise ResolveError('Existing source lock does not match the requested Maven coordinates')
    return record


def artifact_name_for_run(run_id):
    if not re.fullmatch(r'[0-9]+', str(run_id or '')):
        raise ResolveError('A numeric workflow run id is required to look up the source lock')
    return f'source-lock-{run_id}'


def list_run_artifacts(api_base, repository, run_id, token, *, opener=None, retries=3,
                       sleep=time.sleep, backoff=1.0):
    if not re.fullmatch(r'[0-9]+', str(run_id)):
        raise ResolveError('Invalid workflow run id')
    api_base = api_base.rstrip('/')
    name = artifact_name_for_run(run_id)
    matches = []
    page = 1
    while page <= 10:
        url = f'{api_base}/repos/{repository}/actions/runs/{run_id}/artifacts?per_page=100&page={page}'
        payload = github_get_json(url, token, opener=opener, retries=retries, sleep=sleep, backoff=backoff)
        if not isinstance(payload, dict) or not isinstance(payload.get('artifacts'), list):
            raise ResolveError('GitHub artifacts response is malformed')
        artifacts = payload['artifacts']
        for artifact in artifacts:
            if not isinstance(artifact, dict):
                continue
            if artifact.get('name') == name:
                artifact_id = artifact.get('id')
                if type(artifact_id) is not int or artifact_id <= 0:
                    raise ResolveError('Existing source-lock artifact has an invalid id')
                matches.append(artifact)
        total = payload.get('total_count')
        if not isinstance(total, int) or len(artifacts) < 100 or page * 100 >= total:
            break
        page += 1
    if not matches:
        return None
    matches.sort(key=lambda item: (item.get('created_at', ''), item.get('id', 0)))
    return matches[-1]


def download_artifact(api_base, repository, artifact_id, token, *, opener=None, retries=3,
                      sleep=time.sleep, backoff=1.0):
    api_base = api_base.rstrip('/')
    url = f'{api_base}/repos/{repository}/actions/artifacts/{artifact_id}/zip'
    active_opener = opener or urllib.request.build_opener(ArtifactRedirect())
    data = request_bytes(url, token, opener=active_opener, retries=retries, sleep=sleep,
                         backoff=backoff, accept='application/vnd.github+json')
    if len(data) > LOCK_ARTIFACT_MAX_BYTES:
        raise ResolveError('Source-lock artifact archive is unexpectedly large')
    try:
        archive = zipfile.ZipFile(io.BytesIO(data))
    except zipfile.BadZipFile as error:
        raise ResolveError('Source-lock artifact is not a valid archive') from error
    with archive:
        names = archive.namelist()
        if names != ['source-lock.json']:
            raise ResolveError('Source-lock artifact must contain exactly source-lock.json')
        info = archive.getinfo('source-lock.json')
        if info.file_size > LOCK_ARTIFACT_MAX_BYTES:
            raise ResolveError('Source-lock.json is unexpectedly large')
        if (info.external_attr >> 16) & 0o170000 == 0o120000:
            raise ResolveError('Source-lock artifact must not contain symlinks')
        try:
            return json.loads(archive.read(info).decode('utf-8'))
        except (UnicodeDecodeError, json.JSONDecodeError) as error:
            raise ResolveError('Source-lock artifact contains invalid JSON') from error


def find_existing_lock(api_base, repository, run_id, token, *, opener=None, retries=3,
                       sleep=time.sleep, backoff=1.0):
    artifact = list_run_artifacts(api_base, repository, run_id, token, opener=opener,
                                  retries=retries, sleep=sleep, backoff=backoff)
    if artifact is None:
        return None
    if artifact.get('expired'):
        raise ResolveError(f'Existing source-lock artifact {artifact["id"]} is expired; start a new workflow run')
    if isinstance(artifact.get('size_in_bytes'), int) and artifact['size_in_bytes'] > LOCK_ARTIFACT_MAX_BYTES:
        raise ResolveError('Existing source-lock artifact is unexpectedly large')
    record = download_artifact(api_base, repository, artifact['id'], token, opener=opener,
                               retries=retries, sleep=sleep, backoff=backoff)
    return artifact['id'], record


def output(name, value):
    value = str(value)
    if not re.fullmatch(r'[A-Za-z0-9_.-]*', name) or '\n' in value or '\r' in value:
        raise ResolveError('Invalid workflow output')
    if os.environ.get('GITHUB_OUTPUT'):
        with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as stream:
            stream.write(f'{name}={value}\n')


def append_summary(lines):
    destination = os.environ.get('GITHUB_STEP_SUMMARY')
    if not destination:
        return
    try:
        with open(destination, 'a', encoding='utf-8') as stream:
            stream.write('\n'.join(lines) + '\n')
    except OSError:
        pass


def workflow_run_url():
    server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
    repository = os.environ.get('GITHUB_REPOSITORY', '')
    run_id = os.environ.get('GITHUB_RUN_ID', '')
    if server.startswith('https://') and REPOSITORY_RE.fullmatch(repository) \
            and re.fullmatch(r'[0-9]+', run_id):
        return f'{server}/{repository}/actions/runs/{run_id}'
    return ''


def verify_git_head(root, expected_sha, label):
    if not root:
        return
    try:
        completed = subprocess.run(['git', '-C', str(root), 'rev-parse', 'HEAD'],
                                   check=True, capture_output=True, text=True, timeout=30)
    except (OSError, subprocess.SubprocessError) as error:
        raise ResolveError(f'Failed to inspect {label} checkout HEAD') from error
    actual = completed.stdout.strip().lower()
    if actual != expected_sha:
        raise ResolveError(f'{label} checkout HEAD {actual} does not match {expected_sha}')


def resolve_inputs(*, destination, kuayue_sha, policy, kuayue_repository=KUAYUE_REPOSITORY,
                   kuayue_ref='', lock_file=DEFAULT_LOCK_FILE, lattice_sha='',
                   lattice_version='', lattice_maven_url='', run_id='', api_url=DEFAULT_API_URL,
                   token='', restore=True, kuayue_root='', frozen_lock='', opener=None,
                   retries=3, sleep=time.sleep, backoff=1.0):
    kuayue_sha = validate_sha(kuayue_sha, 'kuayue-sha')
    kuayue_repository = validate_repository(kuayue_repository, 'kuayueRepository')
    kuayue_ref = validate_text(kuayue_ref, 'kuayueRef')
    if policy not in POLICIES:
        raise ResolveError(f'Unknown lattice policy {policy!r}; use pinned-source, default-head or maven')
    lattice_sha = (lattice_sha or '').strip()
    lattice_version = (lattice_version or '').strip()
    lattice_maven_url = (lattice_maven_url or '').strip()
    if policy != 'default-head' and lattice_sha:
        raise ResolveError('lattice-sha override is only supported with the default-head policy')
    if policy == 'maven':
        if not lattice_sha or not lattice_version or not lattice_maven_url:
            raise ResolveError('maven policy requires lattice-sha, lattice-version and lattice-maven-url')
    elif policy == 'pinned-source' and (lattice_version or lattice_maven_url):
        raise ResolveError('lattice-version and lattice-maven-url require the maven policy')
    elif policy == 'default-head' and (lattice_version or lattice_maven_url):
        raise ResolveError('lattice-version and lattice-maven-url require the maven policy')
    lock = None
    if policy == 'pinned-source':
        lock = load_lattice_lock(lock_file)
    verify_git_head(kuayue_root, kuayue_sha, 'KuaYue')

    existing_artifact_id = None
    if restore and run_id:
        artifact_name = artifact_name_for_run(run_id)
        found = find_existing_lock(api_url, kuayue_repository, run_id, token,
                                   opener=opener, retries=retries, sleep=sleep, backoff=backoff)
        if found is None:
            try:
                attempt_number = int(os.environ.get('GITHUB_RUN_ATTEMPT', '1') or '1')
            except ValueError:
                attempt_number = 1
            if attempt_number > 1:
                if frozen_lock and Path(frozen_lock).is_file():
                    raw_record = read_json(frozen_lock, 'frozen source lock cache')
                    record = validate_restored_record(
                        raw_record, kuayue_sha=kuayue_sha, policy=policy,
                        kuayue_repository=kuayue_repository, kuayue_ref=kuayue_ref,
                        lock_file_sha=lock['sha'] if lock else '',
                        diagnostic_lattice_sha=validate_sha(lattice_sha, 'lattice-sha') if lattice_sha else '',
                        lattice_sha=lattice_sha, lattice_version=lattice_version,
                        lattice_maven_url=lattice_maven_url)
                    destination = Path(destination)
                    destination.mkdir(parents=True, exist_ok=True)
                    write_json(destination / 'source-lock.json', record)
                    print(f'Restored frozen source lock from cache for rerun attempt {attempt_number}: {frozen_lock}')
                    print(f'Source lock policy={policy} kuayue={record["kuayueRepository"]}@{record["kuayueSha"]} '
                          f'lattice={record["latticeRepository"]} ref={record["latticeRef"]} sha={record["latticeSha"]}')
                    cached_summary = [
                        '### Source input lock (restored from cache)',
                        f'- Result: restored cached source lock for rerun attempt {attempt_number}',
                        f'- Policy: `{record["policy"]}`',
                        f'- KuaYue: `{record["kuayueRepository"]}` `{record["kuayueSha"]}` ({record["kuayueRef"] or "ref not set"})',
                        f'- Lattice: `{record["latticeRepository"]}` `{record["latticeSha"]}` ({record["latticeRef"] or "ref not set"})',
                    ]
                    run_url = workflow_run_url()
                    if run_url:
                        cached_summary.append(f'- Workflow run: {run_url}')
                        print(f'Workflow run: {run_url}')
                    append_summary(cached_summary)
                    output('needs-upload', 'true')
                    output('kuayue-sha', record['kuayueSha'])
                    output('lattice-sha', record['latticeSha'])
                    output('policy', record['policy'])
                    output('lock-file', str(destination / 'source-lock.json'))
                    return record, None, True
                if policy == 'default-head':
                    raise ResolveError(
                        f'No frozen {artifact_name} artifact exists for rerun attempt {attempt_number}; '
                        'start a new workflow run instead of resolving a new upstream HEAD')
        if found is not None:
            existing_artifact_id, raw_record = found
            record = validate_restored_record(
                raw_record, kuayue_sha=kuayue_sha, policy=policy,
                kuayue_repository=kuayue_repository, kuayue_ref=kuayue_ref,
                lock_file_sha=lock['sha'] if lock else '',
                diagnostic_lattice_sha=validate_sha(lattice_sha, 'lattice-sha') if lattice_sha else '',
                lattice_sha=lattice_sha, lattice_version=lattice_version,
                lattice_maven_url=lattice_maven_url)
            destination = Path(destination)
            destination.mkdir(parents=True, exist_ok=True)
            write_json(destination / 'source-lock.json', record)
            print(f'Restored frozen source lock {artifact_name} (artifact {existing_artifact_id})')
            print(f'Source lock policy={policy} kuayue={record["kuayueRepository"]}@{record["kuayueSha"]} '
                  f'lattice={record["latticeRepository"]} ref={record["latticeRef"]} sha={record["latticeSha"]}')
            restored_summary = [
                '### Source input lock (restored)',
                f'- Result: restored existing `{artifact_name}` artifact from this run (artifact id {existing_artifact_id})',
                f'- Policy: `{record["policy"]}`',
                f'- KuaYue: `{record["kuayueRepository"]}` `{record["kuayueSha"]}` ({record["kuayueRef"] or "ref not set"})',
                f'- Lattice: `{record["latticeRepository"]}` `{record["latticeSha"]}` ({record["latticeRef"] or "ref not set"})',
            ]
            run_url = workflow_run_url()
            if run_url:
                restored_summary.append(f'- Workflow run: {run_url}')
                print(f'Workflow run: {run_url}')
            append_summary(restored_summary)
            output('needs-upload', 'false')
            output('existing-artifact-id', existing_artifact_id)
            output('kuayue-sha', record['kuayueSha'])
            output('lattice-sha', record['latticeSha'])
            output('policy', record['policy'])
            output('lock-file', str(destination / 'source-lock.json'))
            return record, existing_artifact_id, False

    if policy == 'pinned-source':
        resolved = {
            'latticeRepository': lock['repository'],
            'latticeRef': lock['ref'] or 'pinned',
            'latticeSha': lock['sha'],
            'requestedRef': lock['ref'] or 'pinned',
        }
        requested_ref = lock['ref'] or 'pinned'
        print(f'Resolved pinned Lattice source lock: repository={LATTICE_REPOSITORY} ref={requested_ref} '
              f'sha={resolved["latticeSha"]}')
    elif policy == 'default-head':
        resolved = resolve_default_head(api_url, token, diagnostic_lattice_sha=lattice_sha,
                                        opener=opener, retries=retries, sleep=sleep, backoff=backoff)
        requested_ref = resolved.get('requestedRef') or resolved['latticeRef']
        print(f'Resolved Lattice default HEAD: requested ref={requested_ref} '
              f'repository={resolved["latticeRepository"]} sha={resolved["latticeSha"]}')
    else:
        resolved = resolve_maven(lattice_sha, lattice_version, lattice_maven_url)
        maven = resolved['latticeMaven']
        print(f'Resolved Maven Lattice dependency: {maven["groupId"]}:{maven["artifactId"]}:{maven["version"]} '
              f'from {maven["repositoryUrl"]} sourceSha={resolved["latticeSha"]}')
        requested_ref = 'maven'

    record = build_record(policy, kuayue_repository, kuayue_ref, kuayue_sha, resolved)
    destination = Path(destination)
    destination.mkdir(parents=True, exist_ok=True)
    write_json(destination / 'source-lock.json', record)
    print(f'Source lock policy={policy} kuayue={record["kuayueRepository"]}@{record["kuayueSha"]} '
          f'lattice={record["latticeRepository"]} ref={record["latticeRef"]} sha={record["latticeSha"]}')
    summary = [
        '### Source input lock',
        f'- Result: resolved new lock for policy `{policy}` (requested ref `{requested_ref}`)',
        f'- KuaYue: `{record["kuayueRepository"]}` `{record["kuayueSha"]}` ({record["kuayueRef"] or "ref not set"})',
        f'- Lattice: `{record["latticeRepository"]}` ref `{record["latticeRef"]}` SHA `{record["latticeSha"]}`',
    ]
    if 'latticeMaven' in record:
        maven = record['latticeMaven']
        summary.append(f'- Lattice Maven: `{maven["groupId"]}:{maven["artifactId"]}:{maven["version"]}` from {maven["repositoryUrl"]}')
    run_url = workflow_run_url()
    if run_url:
        summary.append(f'- Workflow run: {run_url}')
        print(f'Workflow run: {run_url}')
    append_summary(summary)
    output('needs-upload', 'true')
    output('kuayue-sha', record['kuayueSha'])
    output('lattice-sha', record['latticeSha'])
    output('policy', record['policy'])
    output('lock-file', str(destination / 'source-lock.json'))
    return record, None, True


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest='command', required=True)
    resolve = subparsers.add_parser('resolve', help='Resolve or restore the source lock record')
    resolve.add_argument('--destination', required=True)
    resolve.add_argument('--kuayue-sha', required=True)
    resolve.add_argument('--policy', required=True, choices=POLICIES)
    resolve.add_argument('--kuayue-repository', default=os.environ.get('GITHUB_REPOSITORY', KUAYUE_REPOSITORY))
    resolve.add_argument('--kuayue-ref', default=os.environ.get('GITHUB_REF', ''))
    resolve.add_argument('--lock-file', default=str(DEFAULT_LOCK_FILE))
    resolve.add_argument('--frozen-lock', default='')
    resolve.add_argument('--lattice-sha', default='')
    resolve.add_argument('--lattice-version', default='')
    resolve.add_argument('--lattice-maven-url', default='')
    resolve.add_argument('--run-id', default=os.environ.get('GITHUB_RUN_ID', ''))
    resolve.add_argument('--api-url', default=os.environ.get('GITHUB_API_URL', DEFAULT_API_URL))
    resolve.add_argument('--kuayue-root', default='')
    resolve.add_argument('--skip-restore', action='store_true')
    args = parser.parse_args(argv)
    try:
        if args.command == 'resolve':
            api_url = args.api_url
            if not api_url.startswith('https://'):
                raise ResolveError('GITHUB_API_URL must use HTTPS')
            resolve_inputs(
                destination=args.destination,
                kuayue_sha=args.kuayue_sha,
                policy=args.policy,
                kuayue_repository=args.kuayue_repository,
                kuayue_ref=args.kuayue_ref,
                lock_file=args.lock_file,
                frozen_lock=args.frozen_lock,
                lattice_sha=args.lattice_sha,
                lattice_version=args.lattice_version,
                lattice_maven_url=args.lattice_maven_url,
                run_id=args.run_id,
                api_url=api_url,
                token=os.environ.get('GITHUB_TOKEN', ''),
                restore=not args.skip_restore,
                kuayue_root=args.kuayue_root,
            )
    except ResolveError as error:
        print(f'Input resolution failed: {error}', file=sys.stderr)
        append_summary(['### Source input lock', '- Result: failed', f'- Error: {error}'])
        return 1
    except Exception as error:  # pragma: no cover - defensive sanitized failure
        print(f'Input resolution failed: {type(error).__name__}', file=sys.stderr)
        append_summary(['### Source input lock', '- Result: failed', f'- Error: {type(error).__name__}'])
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
