"""Focused SSE reader regressions; uses local socket pairs, no API/DB startup."""
import socket
import threading
import time
import unittest
from http.client import HTTPResponse

from verify_redis_sessions import drain_sse


class SseReaderTests(unittest.TestCase):
    def read_stream(self, mode):
        client, server = socket.socketpair()
        client.settimeout(1)
        stopped = threading.Event()

        def serve():
            try:
                server.sendall(b'HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nContent-Type: text/event-stream\r\n\r\n')
                if mode == 'truncated':
                    server.sendall(b'20\r\nshort')
                    return
                payload = b': heartbeat\n\n'
                while not stopped.is_set():
                    server.sendall(format(len(payload), 'x').encode() + b'\r\n' + payload + b'\r\n')
                    if mode == 'eof':
                        server.sendall(b'0\r\n\r\n')
                        return
                    time.sleep(.01)
            except OSError:
                pass
            finally:
                server.close()

        writer = threading.Thread(target=serve, daemon=True)
        writer.start()
        response = HTTPResponse(client)
        response.begin()
        ended, errors = threading.Event(), []
        reader = threading.Thread(target=drain_sse, args=(response, ended, errors, .1))
        try:
            reader.start()
            reader.join(timeout=2)
            self.assertFalse(reader.is_alive())
            self.assertTrue(response.isclosed())
            return ended.is_set(), errors
        finally:
            stopped.set()
            writer.join(timeout=1)
            client.close()

    def test_remote_eof_counts_as_successful_close(self):
        self.assertEqual((True, []), self.read_stream('eof'))

    def test_live_stream_deadline_is_not_reported_as_remote_close(self):
        self.assertEqual((False, []), self.read_stream('live'))

    def test_truncated_response_is_not_reported_as_successful_close(self):
        ended, errors = self.read_stream('truncated')
        self.assertFalse(ended)
        self.assertEqual(['IncompleteRead'], errors)
