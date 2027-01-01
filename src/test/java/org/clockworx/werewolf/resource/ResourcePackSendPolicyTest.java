package org.clockworx.werewolf.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.clockworx.werewolf.resource.ResourcePackSendPolicy.SessionState;
import org.clockworx.werewolf.resource.ResourcePackSendPolicy.Trigger;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for resource pack send decisions and pack-id filtering.
 */
class ResourcePackSendPolicyTest {

    @Test
    void sendsOnJoinWhenPackHasNotBeenSent() {
        assertTrue(ResourcePackSendPolicy.shouldSend(
            true, SessionState.NONE, false, true, Trigger.JOIN));
    }

    @Test
    void doesNotResendOnTransformOnceLoaded() {
        assertFalse(ResourcePackSendPolicy.shouldSend(
            true, SessionState.LOADED, false, true, Trigger.TRANSFORM));
    }

    @Test
    void doesNotResendOnTransformWhileSendIsPending() {
        assertFalse(ResourcePackSendPolicy.shouldSend(
            true, SessionState.SENT, false, true, Trigger.TRANSFORM));
    }

    @Test
    void resendsAfterFailedOrDeclinedOnlyWhenAllowed() {
        assertTrue(ResourcePackSendPolicy.shouldSend(
            true, SessionState.FAILED, false, true, Trigger.TRANSFORM));
        assertFalse(ResourcePackSendPolicy.shouldSend(
            true, SessionState.FAILED, false, false, Trigger.TRANSFORM));
        assertEquals(SessionState.FAILED, ResourcePackSendPolicy.stateAfterClientStatus("DECLINED"));
        assertEquals(SessionState.FAILED, ResourcePackSendPolicy.stateAfterClientStatus("FAILED_DOWNLOAD"));
    }

    @Test
    void ignoresForeignPackIds() {
        UUID ownPack = ResourcePackSendPolicy.packIdForUrl("http://localhost:8080/resourcepack.zip");
        UUID foreignPack = UUID.fromString("11111111-2222-3333-4444-555555555555");

        assertTrue(ResourcePackSendPolicy.isOwnPack(ownPack, ownPack));
        assertFalse(ResourcePackSendPolicy.isOwnPack(foreignPack, ownPack));
        assertFalse(ResourcePackSendPolicy.isOwnPack(null, ownPack));
        assertFalse(ResourcePackSendPolicy.isOwnPack(ownPack, null));
    }

    @Test
    void resendsWhenUrlOrHashChangedAfterReload() {
        assertTrue(ResourcePackSendPolicy.shouldSend(
            true, SessionState.LOADED, true, true, Trigger.RELOAD));
    }

    @Test
    void resendsWhenPackIdentityChangedEvenIfRetryIsNotAllowed() {
        assertTrue(ResourcePackSendPolicy.shouldSend(
            true, SessionState.FAILED, true, false, Trigger.RELOAD));
    }

    @Test
    void packIdStaysStableForTheSameUrl() {
        String url = "http://localhost:8080/resourcepack.zip";
        assertEquals(ResourcePackSendPolicy.packIdForUrl(url), ResourcePackSendPolicy.packIdForUrl(url));
    }
}
