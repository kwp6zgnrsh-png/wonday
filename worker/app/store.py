"""Persist terminal responses before publishing; one SQLite store per worker replica."""
import json
from pathlib import Path
import sqlite3

from .assessment import payload_hash, response


class ResponseStore:
    def __init__(self, path):
        path = Path(path)
        path.parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(path, timeout=30, isolation_level=None)
        self.db.execute('PRAGMA journal_mode=WAL')
        self.db.execute('PRAGMA synchronous=FULL')
        self.db.execute('CREATE TABLE IF NOT EXISTS score_responses_v1 '
                        '(request_id TEXT PRIMARY KEY, payload_hash TEXT NOT NULL, response TEXT NOT NULL)')

    def process(self, request, calculate):
        fingerprint = payload_hash(request)
        self.db.execute('BEGIN IMMEDIATE')
        try:
            old = self.db.execute('SELECT payload_hash,response FROM score_responses_v1 WHERE request_id=?',
                                  (request['request_id'],)).fetchone()
            if old:
                result = (json.loads(old[1]) if old[0] == fingerprint else
                          response(request,'REJECTED','REQUEST_ID_REUSED'))
            else:
                result = calculate(request)
                self.db.execute('INSERT INTO score_responses_v1 VALUES (?,?,?)',
                    (request['request_id'],fingerprint,json.dumps(result,ensure_ascii=False,allow_nan=False)))
            self.db.execute('COMMIT')
            return result
        except BaseException:
            self.db.execute('ROLLBACK')
            raise

    def close(self):
        self.db.close()
