package org.academy.internal.client.app.music;

import org.academy.internal.client.app.music.netease.NeteaseCredentialManager;
import org.academy.internal.client.app.music.qq.QqCredential;
import org.academy.internal.client.app.music.qq.QqCredentialManager;
import org.academy.internal.common.music.provider.ProviderCredential;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class PlayerMusicCredentialsTest {
    @Test
    void signedOutPlayersCanSearchBothProvidersAnonymously() {
        assertSame(ProviderCredential.ANONYMOUS, PlayerMusicCredentials.fromQq(null));
        assertSame(ProviderCredential.ANONYMOUS, PlayerMusicCredentials.fromNeteaseCookie(null));
        assertSame(ProviderCredential.ANONYMOUS, PlayerMusicCredentials.fromNeteaseCookie(""));
        assertSame(ProviderCredential.ANONYMOUS, PlayerMusicCredentials.fromNeteaseCookie("  "));
    }

    @Test
    void partialQqLoginDataFallsBackToAnonymous() {
        assertSame(ProviderCredential.ANONYMOUS, PlayerMusicCredentials.fromQq(new QqCredential()));
        var missingKey = new QqCredential("123", "", 0, 0, "", "");
        assertSame(ProviderCredential.ANONYMOUS, PlayerMusicCredentials.fromQq(missingKey));
    }

    @Test
    void authenticatedContextsPreserveAccountAndExpiryInformation() {
        var credential = new QqCredential("123", "key", 3600, 1000, "", "");
        assertEquals(ProviderCredential.ofQq("123", "key", 4600), PlayerMusicCredentials.fromQq(credential));
        assertEquals(ProviderCredential.ofCookie("MUSIC_U=token"),
                PlayerMusicCredentials.fromNeteaseCookie("MUSIC_U=token"));
    }

    @Test
    void credentialManagersDeclareNullableReturnsForKotlinInterop() throws NoSuchMethodException {
        // @NullMarked otherwise makes Kotlin assert the result before it can apply a null guard.
        for (var manager : new Class<?>[]{QqCredentialManager.class, NeteaseCredentialManager.class}) {
            var returnType = manager.getDeclaredMethod("getCredential").getAnnotatedReturnType();
            assertNotNull(returnType.getAnnotation(Nullable.class), manager.getSimpleName());
        }
    }
}
