import copy
import unittest
from datetime import datetime, timedelta, timezone
from testflight_profile_validation import BUNDLES, GROUP, validate_profile

class Profiles(unittest.TestCase):
    def setUp(self):
        self.now = datetime.now(timezone.utc)
        self.p = {'ExpirationDate': self.now + timedelta(days=1), 'TeamIdentifier': ['TEAM123456'], 'DeveloperCertificates': [b'synthetic'], 'UUID': 'synthetic-uuid', 'Entitlements': {'application-identifier': 'TEAM123456.' + BUNDLES[0], 'com.apple.developer.team-identifier': 'TEAM123456', 'com.apple.security.application-groups': [GROUP], 'get-task-allow': False, 'aps-environment': 'production'}}
    def check(self, p):
        return validate_profile(p, 'TEAM123456', BUNDLES[0], b'synthetic', self.now)
    def test_valid(self):
        self.assertEqual(self.check(self.p), 'synthetic-uuid')
    def test_invalid(self):
        cases = [('ExpirationDate', self.now), ('TeamIdentifier', ['OTHER']), ('DeveloperCertificates', [b'other']), ('ProvisionedDevices', ['device']), ('ProvisionsAllDevices', True), ('UUID', '')]
        for key, value in cases:
            p = copy.deepcopy(self.p); p[key] = value
            with self.subTest(key=key), self.assertRaises(ValueError): self.check(p)
        for key, value in [('application-identifier', 'wrong'), ('com.apple.developer.team-identifier', 'wrong'), ('com.apple.security.application-groups', []), ('get-task-allow', True), ('aps-environment', 'development')]:
            p = copy.deepcopy(self.p); p['Entitlements'][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError): self.check(p)
    def test_extensions(self):
        for bundle in BUNDLES[1:]:
            p = copy.deepcopy(self.p); p['Entitlements']['application-identifier'] = 'TEAM123456.' + bundle
            del p['Entitlements']['aps-environment']
            self.assertEqual(validate_profile(p, 'TEAM123456', bundle, b'synthetic', self.now), 'synthetic-uuid')

if __name__ == '__main__': unittest.main()
