"""Offline validation primitives for already-decoded App Store profiles.

Not wired into the workflow. CMS signature and revocation checks must be done
separately; parsing a plist alone does not authenticate a provisioning profile.
"""
from datetime import datetime, timezone

BUNDLES = ('com.teydralab.autark', 'com.teydralab.autark.widgets', 'com.teydralab.autark.share')
GROUP = 'group.com.teydralab.autark'


def validate_profile(profile, team, bundle, cert_der, now=None):
    """Fail closed on inconsistent profile content; never return profile data."""
    now = now or datetime.now(timezone.utc)
    def require(condition, reason):
        if not condition:
            raise ValueError(reason)
    require(bundle in BUNDLES, 'unexpected bundle')
    expiration = profile.get('ExpirationDate')
    require(isinstance(expiration, datetime), 'missing expiry')
    if expiration.tzinfo is None:
        expiration = expiration.replace(tzinfo=timezone.utc)
    require(expiration > now, 'expired profile')
    require(profile.get('TeamIdentifier') == [team], 'wrong team')
    require(profile.get('ProvisionedDevices') is None and not profile.get('ProvisionsAllDevices', False), 'not an App Store profile')
    require(cert_der in profile.get('DeveloperCertificates', []), 'certificate does not match profile')
    ent = profile.get('Entitlements', {})
    require(ent.get('application-identifier') == team + '.' + bundle, 'wrong application identifier')
    require(ent.get('com.apple.developer.team-identifier') == team, 'wrong entitlement team')
    require(GROUP in ent.get('com.apple.security.application-groups', []), 'missing app group')
    require(ent.get('get-task-allow') is False, 'debug entitlement enabled or missing')
    if bundle == BUNDLES[0]:
        require(ent.get('aps-environment') == 'production', 'wrong push entitlement')
    require(isinstance(profile.get('UUID'), str) and bool(profile['UUID']), 'missing UUID')
    return profile['UUID']
