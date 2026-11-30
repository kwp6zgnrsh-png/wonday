import csv
import gzip
import json
from pathlib import Path
import tempfile
import unittest
from common import digest,load_snapshot


class FrozenInputTests(unittest.TestCase):
    def fixture(self,root,duplicate=False):
        path=root/'inputs.csv.gz'
        with gzip.open(path,'wt',encoding='utf-8',newline='') as stream:
            writer=csv.DictWriter(stream,fieldnames=['station_code','work_date','period'])
            writer.writeheader();writer.writerow(dict(station_code='s',work_date='2023-01-01',period='train'))
            if duplicate:writer.writerow(dict(station_code='s',work_date='2023-01-01',period='train'))
        meta=root/'manifest.json'
        meta.write_text(json.dumps(dict(snapshot_sha256=digest(path),rows=2 if duplicate else 1,period_rows={'train':2 if duplicate else 1})),encoding='utf-8')
        return path,meta

    def test_valid_snapshot(self):
        with tempfile.TemporaryDirectory() as folder:
            p,m=self.fixture(Path(folder));rows,_=load_snapshot(p,m)
            self.assertEqual(rows[0]['period'],'train')

    def test_changed_bytes_rejected(self):
        with tempfile.TemporaryDirectory() as folder:
            p,m=self.fixture(Path(folder));p.write_bytes(p.read_bytes()+b'x')
            with self.assertRaisesRegex(ValueError,'checksum'):load_snapshot(p,m)

    def test_duplicate_station_day_rejected(self):
        with tempfile.TemporaryDirectory() as folder:
            p,m=self.fixture(Path(folder),True)
            with self.assertRaisesRegex(ValueError,'row/key'):load_snapshot(p,m)


if __name__=='__main__':unittest.main()
