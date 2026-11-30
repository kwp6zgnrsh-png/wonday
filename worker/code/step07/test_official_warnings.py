import unittest
from datetime import date, datetime
from reconstruct_warning_intervals import cities_from_text, parse_commands, intervals_from_commands
from warning_alignment import overlap_minutes


class OfficialWarningTests(unittest.TestCase):
    def bulletin(self, heading, effective, published='2024-07-01 16:00'):
        return dict(published_at=published, input_time='20240701160000', sequence='1', office='109',
                    source_file='fixture', source_sha256='fixture', fields={
                        '발효시각': f'(1) {heading} : {effective}',
                        '해당지역': f'(1) {heading} : 경기도(수원)'})

    def test_effective_time_is_not_announcement_time(self):
        commands, _ = parse_commands([self.bulletin('폭염경보 변경', '2024년 07월 02일 10시 00분')])
        self.assertEqual(commands[0]['effective_at'], '2024-07-02T10:00')

    def test_upgrade_downgrade_and_explicit_release(self):
        records = [self.bulletin(h, f'2024년 07월 02일 {hour}시 00분') for h, hour in [
            ('폭염주의보 발표', '08'), ('폭염경보 변경', '10'),
            ('폭염주의보 변경', '12'), ('폭염경보 변경', '13'), ('폭염주의보 해제', '16')]]
        commands, _ = parse_commands(records)
        intervals, audit, opened, inversions = intervals_from_commands(commands)
        self.assertEqual([(r['start'], r['end']) for r in intervals], [
            ('2024-07-02T10:00', '2024-07-02T12:00'), ('2024-07-02T13:00', '2024-07-02T16:00')])
        self.assertEqual(len(audit), 1)
        self.assertFalse(opened or inversions)

    def test_advisory_is_not_warning(self):
        records = [self.bulletin('호우주의보 발표', '2024년 07월 02일 08시 00분'),
                   self.bulletin('호우주의보 해제', '2024년 07월 02일 16시 00분')]
        commands, _ = parse_commands(records)
        self.assertFalse(intervals_from_commands(commands)[0])

    def test_historical_regions_and_exclusion(self):
        self.assertEqual(cities_from_text('경기도(수원시, 양평군)'), ['수원', '양평'])
        self.assertEqual(len(cities_from_text('경기도')), 31)
        self.assertEqual(len(cities_from_text('경기도(수원 제외)')), 30)
        with self.assertRaises(ValueError): cities_from_text('경기도(수원동부)')

    def test_work_window_half_open_and_overnight(self):
        d = date(2024, 7, 2)
        for start, end, expected in [('07:00', '08:00', 0), ('17:00', '18:00', 0),
                                     ('07:00', '08:01', 1), ('08:00', '17:00', 540)]:
            self.assertEqual(overlap_minutes(datetime.fromisoformat(f'{d}T{start}'),
                                            datetime.fromisoformat(f'{d}T{end}'), d), expected)
        self.assertEqual(overlap_minutes(datetime(2024,7,1,23), datetime(2024,7,3,3), d), 540)


if __name__ == '__main__': unittest.main()
