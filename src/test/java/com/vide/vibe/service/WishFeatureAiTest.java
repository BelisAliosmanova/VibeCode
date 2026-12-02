package com.vide.vibe.service;

import com.vide.vibe.model.Category;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class WishFeatureAiTest {

    private static final String DESCRIPTION = "I want an app that makes calls through video";
    private static final String SCREENSHOT_DESCRIPTION = "I want an app that makes call though video";
    private static final String GEMINI_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent";
    private final ObjectMapper json = new ObjectMapper();
    private WishFeatureAi ai;
    private MockRestServiceServer server;

    @BeforeEach
    void configureAi() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        ai = new WishFeatureAi("test-key", "gemini-3.1-flash-lite", builder.build());
    }

    @Test
    void returnsNormalizedTagsFromStructuredResponse() {
        server.expect(requestTo(GEMINI_URL))
                .andExpect(header("x-goog-api-key", "test-key"))
                .andExpect(request -> {
                    var body = json.readTree(((MockClientHttpRequest) request).getBodyAsString());
                    var input = json.readTree(body.at("/contents/0/parts/0/text").asString());
                    assertEquals(DESCRIPTION, input.path("description").asString());
                    assertEquals("video calls", input.path("catalog").get(0).asString());
                    assertEquals("APPLICATION_JSON", body.at("/generationConfig/responseFormat/text/mimeType").asString());
                    assertEquals("array", body.at("/generationConfig/responseFormat/text/schema/properties/features/type").asString());
                })
                .andRespond(withSuccess(response(List.of(" Video Calls ", "video calls", "invalid, tag",
                        "Screen Sharing", "Recording")), MediaType.APPLICATION_JSON));

        assertEquals(Optional.of(List.of("video calls", "screen sharing")),
                ai.suggest(DESCRIPTION, List.of("video calls"), 2));
        server.verify();
    }

    @Test
    void previewsMatchesWithoutWaitingForGemini() {
        assertEquals(List.of("video calls"), emptyCatalog().previewForDescription(DESCRIPTION, 5));
        server.verify();
    }

    @Test
    void keepsIntentionalEmptyAiSelection() {
        server.expect(requestTo(GEMINI_URL))
                .andRespond(withSuccess(response(List.of()), MediaType.APPLICATION_JSON));
        var catalog = emptyCatalog();

        assertEquals(List.of(), catalog.suggestForDescription("I don't want an app that makes call though video", 5));
        server.verify();
    }

    @Test
    void recognizesScreenshotWordingWhenGeminiReturnsNoTags() {
        server.expect(requestTo(GEMINI_URL))
                .andRespond(withSuccess(response(List.of()), MediaType.APPLICATION_JSON));
        var catalog = emptyCatalog();

        assertEquals(List.of("video calls"), catalog.suggestForDescription(SCREENSHOT_DESCRIPTION, 5));
        server.verify();
    }

    @Test
    void fallsBackToLocalMatchingWhenAiIsUnavailable() {
        server.expect(requestTo(GEMINI_URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        var catalog = emptyCatalog();

        assertEquals(List.of("video calls"), catalog.suggestForDescription(SCREENSHOT_DESCRIPTION, 5));
        server.verify();
    }

    private WishFeatureCatalog emptyCatalog() {
        var categories = new CategoryService(null, null, null, null, null) {
            @Override
            public Map<UUID, Long> getAppCountByEntry() {
                return Map.of();
            }

            @Override
            public List<Category> findAllFilterVisible() {
                return List.of();
            }
        };
        return new WishFeatureCatalog(categories, ai);
    }

    private String response(List<String> features) {
        String text = json.writeValueAsString(Map.of("features", features));
        int split = text.length() / 2;
        var parts = List.of(Map.of("thought", true, "text", "Internal reasoning"),
                Map.of("text", text.substring(0, split)), Map.of("text", text.substring(split)));
        return json.writeValueAsString(Map.of("candidates", List.of(
                Map.of("finishReason", "STOP", "content", Map.of("parts", parts)))));
    }
}
