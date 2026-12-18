package com.nadia.plugin.blogwatcher;

import com.nadia.app.plugin.api.NadiaPluginContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BlogWatcherPluginTest {

    @Test
    void parsesRssAndJsonFeedsAndTracksStateLocally(@TempDir Path tempDir) throws Exception {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getPluginDataDir(BlogWatcherPlugin.PLUGIN_ID)).thenReturn(tempDir);

        BlogWatcherTool tool = new BlogWatcherTool(ctx) {
            @Override
            protected String fetchUrl(String url) {
                if (url.endsWith("/feed")) {
                    return "<rss><channel><item><title>Hello PF4J</title><link>https://example.com/1</link><guid>g1</guid><description>Summary body</description></item></channel></rss>";
                }
                return "<html><head><link rel=\"alternate\" type=\"application/rss+xml\" href=\"/feed\"/></head></html>";
            }
        };

        String first = tool.checkBlog("https://example.com");
        assertTrue(first.contains("\"newPostDetected\": true"));
        assertTrue(first.contains("Hello PF4J"));
        verify(ctx).storeBrief(eq("news"), eq("BlogWatcher"), eq("blog_g1"), contains("Hello PF4J"));

        String second = tool.checkBlog("https://example.com");
        assertTrue(second.contains("\"newPostDetected\": false"));

        List<BlogWatcherTool.BlogPost> jsonPosts = tool.parseJsonFeed("[{\"id\":42,\"link\":\"https://wp.test/p\",\"title\":{\"rendered\":\"WP Title\"},\"excerpt\":{\"rendered\":\"WP Excerpt\"}}]");
        assertEquals(1, jsonPosts.size());
        assertEquals("WP Title", jsonPosts.get(0).title);
    }
}
