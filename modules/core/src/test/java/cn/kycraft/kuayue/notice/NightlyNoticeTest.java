package cn.kycraft.kuayue.notice;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NightlyNoticeTest {
    @Test
    void detectsNightlyBuildsFromVersionSuffix() {
        assertTrue(NightlyNotice.isNightlyVersion("2.0.0-nightly-20261221-0123456789ab"));
        assertTrue(NightlyNotice.isNightlyVersion("2.0.0-nightly-0123456789ab"));
        assertTrue(NightlyNotice.isNightlyVersion("2.0.0-nightly-20261221-local"));
        assertTrue(NightlyNotice.isNightlyVersion("2.0.0-nightly-local"));
        assertTrue(NightlyNotice.isNightlyVersion("3.4.5-nightly-deadbeef0000"));
    }

    @Test
    void ignoresOtherChannelsAndMalformedVersions() {
        assertFalse(NightlyNotice.isNightlyVersion("2.0.0"));
        assertFalse(NightlyNotice.isNightlyVersion("2.0.0-release"));
        assertFalse(NightlyNotice.isNightlyVersion("2.0.0-alpha.1"));
        assertFalse(NightlyNotice.isNightlyVersion("2.0.0-beta.2"));
        assertFalse(NightlyNotice.isNightlyVersion("2.0.0-rc.1"));
        assertFalse(NightlyNotice.isNightlyVersion("2.0.0-internal"));
        assertFalse(NightlyNotice.isNightlyVersion("2.0.0-internal-0123456789ab"));
        assertFalse(NightlyNotice.isNightlyVersion("2.0.0-nightly"));
        assertFalse(NightlyNotice.isNightlyVersion("nightly-local"));
        assertFalse(NightlyNotice.isNightlyVersion(""));
        assertFalse(NightlyNotice.isNightlyVersion(null));
    }
}
