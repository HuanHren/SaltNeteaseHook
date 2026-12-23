package local.salt.netease.host;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import local.salt.netease.playback.HostCapabilities;

import org.junit.After;
import org.junit.Test;

public class HostObservationRegistryTest {
    @After
    public void tearDown() {
        HostObservationRegistry.beginHostInitialization(false);
    }

    @Test
    public void verifiedHostExposesOnlyInstalledObservers() {
        HostObservationRegistry.beginHostInitialization(true);
        HostObservationRegistry.setQueueObservation(true);
        HostObservationRegistry.setPlaybackObservation(false);
        HostObservationRegistry.setServiceObservation(true);

        HostCapabilities capabilities = HostObservationRegistry.capabilities(true);
        assertTrue(HostObservationRegistry.isVersionSupported());
        assertTrue(capabilities.hasQueueSubmission());
        assertTrue(capabilities.hasExplicitStartIndex());
        assertTrue(capabilities.hasQueueObservation());
        assertFalse(capabilities.hasPlaybackObservation());
        assertTrue(HostObservationRegistry.hasServiceObservation());
    }

    @Test
    public void unsupportedVersionOverridesStaleObserverSwitches() {
        HostObservationRegistry.beginHostInitialization(true);
        HostObservationRegistry.setQueueObservation(true);
        HostObservationRegistry.setPlaybackObservation(true);
        HostObservationRegistry.beginHostInitialization(false);
        HostObservationRegistry.setQueueObservation(true);
        HostObservationRegistry.setPlaybackObservation(true);

        HostCapabilities capabilities = HostObservationRegistry.capabilities(true);
        assertFalse(HostObservationRegistry.isVersionSupported());
        assertFalse(capabilities.hasQueueSubmission());
        assertFalse(capabilities.hasExplicitStartIndex());
        assertFalse(capabilities.hasQueueObservation());
        assertFalse(capabilities.hasPlaybackObservation());
        assertFalse(HostObservationRegistry.hasServiceObservation());
    }

    @Test
    public void missingContractDoesNotEraseIndependentObserverFacts() {
        HostObservationRegistry.beginHostInitialization(true);
        HostObservationRegistry.setQueueObservation(true);
        HostObservationRegistry.setPlaybackObservation(true);

        HostCapabilities unavailable = HostObservationRegistry.capabilities(false);
        assertFalse(unavailable.hasQueueSubmission());
        assertFalse(unavailable.hasQueueObservation());
        assertFalse(unavailable.hasPlaybackObservation());
    }
}
