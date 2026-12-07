#!/usr/bin/env python3
"""Read-only Redis AUTH/PING preflight for deployment/startup. No secret output."""
import os
import socket
import sys


def command(sock, stream, *parts):
    encoded = [str(part).encode() for part in parts]
    sock.sendall(b'*' + str(len(encoded)).encode() + b'\r\n' + b''.join(
        b'$' + str(len(part)).encode() + b'\r\n' + part + b'\r\n' for part in encoded))
    prefix, value = stream.read(1), stream.readline().rstrip(b'\r\n')
    if prefix != b'+':
        raise RuntimeError('Redis authentication or PING rejected')
    return value


def main():
    password = os.environ.get('REDIS_PASSWORD', '')
    if not password or password.startswith(('replace-', 'change-')):
        print('Redis preflight failed: configure REDIS_PASSWORD.', file=sys.stderr)
        return 1
    try:
        host, port = os.environ.get('REDIS_HOST', '127.0.0.1'), int(os.environ.get('REDIS_PORT', '6379'))
        with socket.create_connection((host, port), timeout=3) as sock:
            with sock.makefile('rb') as stream:
                if command(sock, stream, 'AUTH', password) != b'OK' or command(sock, stream, 'PING') != b'PONG':
                    raise RuntimeError('Redis preflight rejected')
    except (OSError, ValueError, RuntimeError):
        print('Redis preflight failed: check host/port/password and server readiness.', file=sys.stderr)
        return 1
    print('Redis preflight passed (AUTH/PING).')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
