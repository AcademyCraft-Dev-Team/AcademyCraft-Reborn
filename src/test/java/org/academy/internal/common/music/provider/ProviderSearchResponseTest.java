package org.academy.internal.common.music.provider;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderSearchResponseTest {
    @Test
    void qqDesktopSearchPreservesQueryAndRequiredParameters() {
        var query = "某科学的超电磁炮 \"only my railgun\" \\";
        var request = QqProvider.buildSearchRequest(query);
        var serialized = json(request.toString());
        var req = serialized.getAsJsonObject("req");
        var param = req.getAsJsonObject("param");

        assertEquals("music.search.SearchCgiService", req.get("module").getAsString());
        assertEquals("DoSearchForQQMusicDesktop", req.get("method").getAsString());
        assertEquals("19", serialized.getAsJsonObject("comm").get("ct").getAsString());
        assertEquals(query, param.get("query").getAsString());
        assertEquals(0, param.get("search_type").getAsInt());
        assertEquals(1, param.get("page_num").getAsInt());
        assertEquals(20, param.get("num_per_page").getAsInt());
        assertFalse(param.has("grp"));
    }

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

    @Test
    void qqFilteredEmptySearchIsReportedAsFailure() {
        var failure = assertThrows(IOException.class, () -> QqProvider.parseSearchResponse(json("""
                {"code":0,"req":{"code":0,"data":{"code":0,"meta":{"is_filter":-2},
                "body":{"song":{"list":[]}}}}}
                """)));

        assertTrue(failure.getMessage().contains("is_filter=-2"));
    }

    @Test
    void qqSearchDataErrorsKeepUpstreamCode() {
        var failure = assertThrows(IOException.class, () -> QqProvider.parseSearchResponse(json("""
                {"code":0,"req":{"code":0,"data":{"code":500,"body":{"song":{"list":[]}}}}}
                """)));

        assertTrue(failure.getMessage().contains("code=500"));
    }

    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }
}
