package org.academy.internal.common.music.provider;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderSearchResponseTest {
    @Test
    void neteaseSearchParsesMetadata() throws IOException {
        var results = NeteaseProvider.parseSearchResponse(json("""
                {"code":200,"result":{"songs":[{"id":725692,"name":"only my railgun","dt":257093,
                "fee":1,"ar":[{"name":"fripSide"}],"al":{"picUrl":"https://example.com/cover.jpg"}}]}}
                """));

        assertEquals(1, results.size());
        assertEquals(new ProviderSearchResult("725692", "only my railgun", "fripSide", 257, true,
                "https://example.com/cover.jpg"), results.getFirst());
    }

    @Test
    void neteaseServiceErrorsAreNotReportedAsZeroSearchResults() {
        var failure = assertThrows(IOException.class, () -> NeteaseProvider.parseSearchResponse(
                json("""
                        {"code":301,"message":"需要登录"}
                        """)
        ));
        assertTrue(failure.getMessage().contains("301"));
        assertTrue(failure.getMessage().contains("需要登录"));
    }

    @Test
    void neteaseEmptySearchIsStillSuccessful() throws IOException {
        assertTrue(NeteaseProvider.parseSearchResponse(json("""
                {"code":200,"result":{"songCount":0}}
                """)).isEmpty());
    }

    @Test
    void qqSearchKeepsDurationAndArtworkForSharedPlayback() throws IOException {
        var results = QqProvider.parseSearchResponse(json("""
                {"code":0,"req":{"code":0,"data":{"body":{"song":{"list":[{
                "mid":"track","name":"Song","interval":257,"singer":[{"name":"Singer"}],
                "pay":{"pay_play":1},"album":{"mid":"album"}
                }]}}}}}
                """));
        assertEquals(1, results.size());
        assertEquals(new ProviderSearchResult("track", "Song", "Singer", 257, true,
                "https://y.qq.com/music/photo_new/T002R300x300M000album.jpg"), results.getFirst());
    }

    @Test
    void qqPermissionAndMalformedResponsesAreNotReportedAsZeroResults() {
        var failure = assertThrows(IOException.class, () -> QqProvider.parseSearchResponse(
                json("""
                        {"code":0,"req":{"code":104009}}
                        """)
        ));
        assertTrue(failure.getMessage().contains("104009"));
        assertThrows(IOException.class, () -> QqProvider.parseSearchResponse(
                json("""
                        {"code":0,"req":{"code":0,"data":{}}}
                        """)
        ));
    }

    @Test
    void qqRejectionKeepsUpstreamCodeWithoutAssumingRateLimiting() {
        var failure = assertThrows(IOException.class, () -> QqProvider.parseSearchResponse(json("""
                {"code":0,"req":{"code":2001,"data":{"meta":{"is_filter":-12}}}}
                """)));
        assertTrue(failure.getMessage().contains("code=2001"));
        assertTrue(failure.getMessage().contains("请求被拒绝"));
    }

    @Test
    void qqEmptySearchIsStillSuccessful() throws IOException {
        assertTrue(QqProvider.parseSearchResponse(json("""
                {"code":0,"req":{"code":0,"data":{"body":{"song":{"list":[]}}}}}
                """)).isEmpty());
    }

    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }
}
