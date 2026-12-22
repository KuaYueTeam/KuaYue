#!/usr/bin/env python3
"""Run a Gradle command with bounded retries for transient dependency downloads.

Only dependency resolution/download errors (Could not get/download/resolve plus
rate-limit, 5xx, timeout or connection-reset markers) are retried. Compilation
failures, failing tests and HTTP 401/403 responses fail immediately.
"""
from __future__ import annotations

import re
import subprocess
import sys
import threading
import time
from pathlib import Path

GRADLE_ATTEMPTS = 3
GRADLE_RETRY_DELAY_SECONDS = 5
TRANSIENT_DOWNLOAD_MARKERS = (
    'status code 429',
    'too many requests',
    'status code 502',
    'status code 503',
    'status code 504',
    'connection reset',
    'connection timed out',
    'connect timed out',
    'read timed out',
    'tls handshake timeout',
    'temporary failure in name resolution',
)
TRANSIENT_DOWNLOAD_PREFIXES = ('could not get', 'could not download', 'could not resolve')
NETWORK_MARKERS = (
    'timed out',
    'sockettimeoutexception',
    'connection reset',
    'connection refused',
    'network is unreachable',
    'too many requests',
)
PERMANENT_FAILURE_MARKERS = re.compile(r'there were failing tests|compilation failed|assertionerror')
FATAL_HTTP_MARKERS = re.compile(r'status code (?:401|403)\b')
TRANSIENT_HTTP_MARKERS = re.compile(r'status code (?:429|5[0-9]{2})\b')
TIMEOUT_RETURN_CODE = 124


def is_transient_download_error(output):
    """Return True only for dependency download/resolution transient failures."""
    if not isinstance(output, str):
        return False
    text = output.lower()
    if 'failure: build failed with an exception.' in text:
        text = text.split('failure: build failed with an exception.', 1)[1]
        text = text.split('* try:', 1)[0]
    if PERMANENT_FAILURE_MARKERS.search(text):
        return False
    if FATAL_HTTP_MARKERS.search(text):
        return False
    return (
        any(prefix in text for prefix in TRANSIENT_DOWNLOAD_PREFIXES)
        and (
            any(marker in text for marker in TRANSIENT_DOWNLOAD_MARKERS + NETWORK_MARKERS)
            or TRANSIENT_HTTP_MARKERS.search(text) is not None
        )
    )


def execute_command(command, *, cwd=None, timeout=None, env=None, stream=False, output_stream=None):
    """Run one command, optionally streaming merged stdout/stderr live."""
    args = [str(part) for part in command]
    if not args:
        raise ValueError('A command is required')
    destination = output_stream if output_stream is not None else (sys.stdout if stream else None)
    process = subprocess.Popen(
        args,
        cwd=str(cwd) if cwd is not None else None,
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        bufsize=1,
        encoding='utf-8',
        errors='replace',
    )
    chunks = []

    def pump():
        assert process.stdout is not None
        for line in process.stdout:
            chunks.append(line)
            if destination is not None:
                destination.write(line)
                destination.flush()

    reader = threading.Thread(target=pump, daemon=True)
    reader.start()
    timed_out = False
    try:
        return_code = process.wait(timeout=timeout)
    except subprocess.TimeoutExpired:
        timed_out = True
        process.kill()
        try:
            process.wait(timeout=30)
        except subprocess.TimeoutExpired:
            process.kill()
        return_code = TIMEOUT_RETURN_CODE
    finally:
        reader.join()
        if process.stdout is not None:
            process.stdout.close()
    return {
        'command': args,
        'returnCode': return_code,
        'output': ''.join(chunks),
        'timedOut': timed_out,
    }


def run_with_retries(command, *, cwd=None, timeout=None, env=None, stream=False, output_stream=None,
                     attempts=GRADLE_ATTEMPTS, delay=GRADLE_RETRY_DELAY_SECONDS,
                     sleep=time.sleep, execute=None):
    """Run a command up to `attempts` times for transient download failures."""
    runner = execute or execute_command
    attempts = max(1, int(attempts))
    result = None
    for attempt in range(1, attempts + 1):
        result = runner(command, cwd=cwd, timeout=timeout, env=env, stream=stream,
                        output_stream=output_stream)
        result.setdefault('timedOut', False)
        result['attempts'] = attempt
        if result['returnCode'] == 0:
            result['transientFailure'] = False
            return result
        transient = bool(result.get('timedOut')) or is_transient_download_error(result.get('output', ''))
        if attempt >= attempts or not transient:
            result['transientFailure'] = transient
            return result
        wait_seconds = delay * attempt
        notice = (f'Transient Gradle dependency download failure (attempt {attempt}/{attempts}); '
                  f'retrying in {wait_seconds}s')
        print(notice, flush=True)
        if wait_seconds:
            sleep(wait_seconds)
    return result


def parse_cli(argv):
    cwd = ''
    timeout = None
    index = 0
    while index < len(argv):
        token = argv[index]
        if token == '--':
            index += 1
            break
        if token == '--cwd':
            if index + 1 >= len(argv):
                raise ValueError('--cwd requires a directory')
            cwd = argv[index + 1]
            index += 2
        elif token.startswith('--cwd='):
            cwd = token.split('=', 1)[1]
            index += 1
        elif token == '--timeout':
            if index + 1 >= len(argv):
                raise ValueError('--timeout requires seconds')
            timeout = float(argv[index + 1])
            index += 2
        elif token.startswith('--timeout='):
            timeout = float(token.split('=', 1)[1])
            index += 1
        elif token in ('-h', '--help'):
            return None, None, None
        elif token.startswith('-'):
            raise ValueError(f'Unknown gradle_retry option: {token}')
        else:
            break
    command = list(argv[index:])
    if not command:
        raise ValueError('A command is required after --')
    if timeout is not None and timeout <= 0:
        raise ValueError('--timeout must be positive')
    return cwd, timeout, command


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    try:
        cwd, timeout, command = parse_cli(argv)
    except ValueError as error:
        print(f'gradle_retry failed: {error}', file=sys.stderr)
        return 2
    if command is None:
        print(__doc__.strip())
        return 0
    working_dir = Path(cwd) if cwd else None
    if working_dir is not None and not working_dir.is_dir():
        print(f'gradle_retry working directory does not exist: {working_dir}', file=sys.stderr)
        return 2
    try:
        result = run_with_retries(command, cwd=working_dir, timeout=timeout, stream=True,
                                  output_stream=sys.stdout)
    except OSError as error:
        print(f'gradle_retry failed to start command: {type(error).__name__}: {error}', file=sys.stderr)
        return 1
    code = result.get('returnCode', 1)
    if code != 0:
        print(f'Gradle command failed after {result.get("attempts", 1)} attempt(s) with exit code {code}',
              file=sys.stderr)
    return code if 0 <= code <= 255 else 1


if __name__ == '__main__':
    sys.exit(main())
