package org.academy.internal.common.music.provider;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QqRequestSignerTest {
    @Test
    void matchesWebProtocolVectorsIncludingUtf8() {
        assertEquals("zzb98ffe087addcnuyjec90xpfdilcqea80d149dc", QqRequestSigner.sign(""));
        assertEquals("zzb54b0bca3tbwb1hw2zskxzu8buwbpq83199399", QqRequestSigner.sign("{}"));
        assertEquals("zzbf9f53e58nonzx07iqs8rejorqgjw272c032d", QqRequestSigner.sign("某科学的超电磁炮"));
    }

    @Test
    void signsTheSerializedDesktopSearchPayload() {
        var payload = QqProvider.buildSearchRequest("only my railgun").toString();

        assertEquals("zzb28469c38urcwgdatcyhjjwu6czgiw53769684", QqRequestSigner.sign(payload));
    }
}
