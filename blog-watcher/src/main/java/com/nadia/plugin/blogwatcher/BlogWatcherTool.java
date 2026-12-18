package com.nadia.plugin.blogwatcher;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.annotation.NadiaTool;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import com.nadia.app.plugin.api.PluginChatTurn;
import org.pf4j.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PF4J {@link NadiaToolExtension} for monitoring RSS/Atom and WordPress JSON blog feeds,
 * tracking last-seen GUIDs in plugin-local JSON storage, summarizing new posts, and archiving briefs.
 */
@Extension
public class BlogWatcherTool implements NadiaToolExtension {

    private static final Logger log = LoggerFactory.getLogger(BlogWatcherTool.class);
    private static final Pattern LINK_TAG_PATTERN = Pattern.compile("<link\\s+[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HREF_ATTR_PATTERN = Pattern.compile("href=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    private final NadiaPluginContext context;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public BlogWatcherTool() {
        this(null);
    }

    public BlogWatcherTool(NadiaPluginContext context) {
        this.context = context;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .build();
        this.objectMapper = new ObjectMapper();
    }

    public static class BlogPost {
        public String title = "";
        public String link = "";
        public String guid = "";
        public String content = "";
    }

    @NadiaTool(name = "checkBlog", description = "Checks a blog or technical publication for new posts. Auto-discovers RSS/Atom/JSON feed endpoints, detects new entries since last check, summarizes them with AI, and saves them to Briefs.")
    public String checkBlog(String blogUrl) {
        log.info("[BlogWatcherTool] Checking blog: {}", blogUrl);
        if (blogUrl == null || blogUrl.trim().isEmpty()) {
            return "{\"error\": \"URL cannot be empty.\"}";
        }
        String normalizedUrl = blogUrl.trim();
        try {
            String feedUrl = discoverFeedUrl(normalizedUrl);
            if (feedUrl == null) {
                return "{\"error\": \"Could not discover valid RSS/Atom or WordPress JSON feed at: " + normalizedUrl + "\"}";
            }

            String feedContent = fetchUrl(feedUrl);
            List<BlogPost> posts = (feedUrl.contains("wp-json") || feedContent.trim().startsWith("["))
                    ? parseJsonFeed(feedContent)
                    : parseXmlFeed(feedContent);

            if (posts.isEmpty()) {
                return "{\"newPostDetected\": false, \"message\": \"No posts found in feed: " + feedUrl + "\"}";
            }

            BlogPost newestPost = posts.get(0);
            Map<String, String> state = loadState();
            String lastGuid = state.get(normalizedUrl);

            if (lastGuid != null && lastGuid.equals(newestPost.guid)) {
                return "{\"newPostDetected\": false, \"message\": \"No new posts since last check. Last checked: " + lastGuid + "\"}";
            }

            List<BlogPost> newPosts = new ArrayList<>();
            for (BlogPost post : posts) {
                if (lastGuid == null) {
                    newPosts.add(post);
                    break;
                }
                if (post.guid.equals(lastGuid)) {
                    break;
                }
                newPosts.add(post);
                if (newPosts.size() >= 3) {
                    break;
                }
            }

            List<String> summarizedTitles = new ArrayList<>();
            for (BlogPost post : newPosts) {
                String summary = summarizePost(post.title, post.content);
                String briefMarkdown = String.format("[%s](%s)\n\n%s", post.title, post.link, summary);
                if (context != null) {
                    context.storeBrief("news", "BlogWatcher", "blog_" + post.guid, briefMarkdown);
                    context.publishEvent("blog", "new_post", normalizedUrl, post.title + " (" + post.link + ")");
                }
                summarizedTitles.add(post.title);
            }

            state.put(normalizedUrl, newestPost.guid);
            saveState(state);

            return String.format("{\"newPostDetected\": true, \"summarizedCount\": %d, \"posts\": %s}",
                    summarizedTitles.size(), objectMapper.writeValueAsString(summarizedTitles));
        } catch (Exception e) {
            log.error("[BlogWatcherTool] Error checking blog: ", e);
            return "{\"error\": \"Error checking blog: " + e.getMessage() + "\"}";
        }
    }

    private Path getStateFile() {
        Path dir = (context != null)
                ? context.getPluginDataDir(BlogWatcherPlugin.PLUGIN_ID)
                : Path.of(System.getProperty("java.io.tmpdir"), "nadia-blog-watcher");
        return dir.resolve("blog_watcher_state.json");
    }

    private synchronized Map<String, String> loadState() {
        Path file = getStateFile();
        if (Files.exists(file)) {
            try {
                return new LinkedHashMap<>(objectMapper.readValue(file.toFile(), new TypeReference<Map<String, String>>() {}));
            } catch (Exception e) {
                log.warn("[BlogWatcherTool] Failed to load state file: {}", e.getMessage());
            }
        }
        return new LinkedHashMap<>();
    }

    private synchronized void saveState(Map<String, String> state) {
        try {
            Path file = getStateFile();
            Files.createDirectories(file.getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), state);
        } catch (Exception e) {
            log.warn("[BlogWatcherTool] Failed to save state file: {}", e.getMessage());
        }
    }

    protected String fetchUrl(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url)).GET().build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        return response.body();
    }

    private String discoverFeedUrl(String blogUrl) {
        try {
            String html = fetchUrl(blogUrl);
            Matcher linkMatcher = LINK_TAG_PATTERN.matcher(html);
            while (linkMatcher.find()) {
                String linkTag = linkMatcher.group();
                if (linkTag.contains("type=\"application/rss+xml\"") || linkTag.contains("type='application/rss+xml'")
                        || linkTag.contains("type=\"application/atom+xml\"") || linkTag.contains("type='application/atom+xml'")) {
                    Matcher hrefMatcher = HREF_ATTR_PATTERN.matcher(linkTag);
                    if (hrefMatcher.find()) {
                        return resolveRelativeUrl(blogUrl, hrefMatcher.group(1));
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[BlogWatcherTool] Header discovery failed for URL: {}. Error: {}", blogUrl, e.getMessage());
        }

        String base = blogUrl.endsWith("/") ? blogUrl.substring(0, blogUrl.length() - 1) : blogUrl;
        String[] probes = {"/feed", "/rss.xml", "/atom.xml", "/wp-json/wp/v2/posts?per_page=5"};
        for (String probe : probes) {
            String target = base + probe;
            try {
                HttpRequest request = HttpRequest.newBuilder().uri(URI.create(target)).GET().build();
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    String body = response.body().trim();
                    if (probe.contains("wp-json") ? body.startsWith("[") : body.startsWith("<")) {
                        return target;
                    }
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private String resolveRelativeUrl(String base, String relative) {
        try {
            return new URI(base).resolve(relative).toString();
        } catch (Exception e) {
            return relative;
        }
    }

    private String summarizePost(String title, String content) {
        if (context != null) {
            try {
                String summaryPrompt = String.format(
                        "Summarize the following blog post in 2-3 concise sentences.\nTitle: %s\nContent: %s",
                        title, content);
                List<PluginChatTurn> turns = context.submitChatQuery("blog-watcher-summary", summaryPrompt, null, null, null);
                if (turns != null && !turns.isEmpty()) {
                    String reply = turns.get(turns.size() - 1).text();
                    if (reply != null && !reply.isBlank()) {
                        return reply.trim();
                    }
                }
            } catch (Exception e) {
                log.warn("[BlogWatcherTool] Summarization failed, using excerpt fallback: {}", e.getMessage());
            }
        }
        return fallbackExcerpt(content);
    }

    private String fallbackExcerpt(String content) {
        if (content != null && content.length() > 200) {
            return content.substring(0, 197) + "...";
        }
        return content != null ? content : "";
    }

    public List<BlogPost> parseXmlFeed(String xml) throws Exception {
        List<BlogPost> posts = new ArrayList<>();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        org.w3c.dom.Document doc = builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        doc.getDocumentElement().normalize();

        org.w3c.dom.NodeList items = doc.getElementsByTagName("item");
        if (items.getLength() > 0) {
            for (int i = 0; i < items.getLength(); i++) {
                org.w3c.dom.Element el = (org.w3c.dom.Element) items.item(i);
                BlogPost post = new BlogPost();
                post.title = getTagValue(el, "title");
                post.link = getTagValue(el, "link");
                post.guid = getTagValue(el, "guid");
                if (post.guid.isEmpty()) post.guid = getTagValue(el, "pubDate");
                if (post.guid.isEmpty()) post.guid = post.link;
                post.content = getTagValue(el, "description");
                if (post.content.isEmpty()) post.content = getTagValue(el, "content:encoded");
                posts.add(post);
            }
        } else {
            org.w3c.dom.NodeList entries = doc.getElementsByTagName("entry");
            for (int i = 0; i < entries.getLength(); i++) {
                org.w3c.dom.Element el = (org.w3c.dom.Element) entries.item(i);
                BlogPost post = new BlogPost();
                post.title = getTagValue(el, "title");
                org.w3c.dom.NodeList linkNodes = el.getElementsByTagName("link");
                if (linkNodes.getLength() > 0) {
                    post.link = ((org.w3c.dom.Element) linkNodes.item(0)).getAttribute("href");
                }
                post.guid = getTagValue(el, "id");
                if (post.guid.isEmpty()) post.guid = getTagValue(el, "updated");
                if (post.guid.isEmpty()) post.guid = post.link;
                post.content = getTagValue(el, "summary");
                if (post.content.isEmpty()) post.content = getTagValue(el, "content");
                posts.add(post);
            }
        }
        return posts;
    }

    private String getTagValue(org.w3c.dom.Element element, String tagName) {
        org.w3c.dom.NodeList nodeList = element.getElementsByTagName(tagName);
        if (nodeList.getLength() > 0) {
            return nodeList.item(0).getTextContent().trim();
        }
        String localName = tagName.contains(":") ? tagName.substring(tagName.indexOf(":") + 1) : tagName;
        nodeList = element.getElementsByTagNameNS("*", localName);
        if (nodeList.getLength() > 0) {
            return nodeList.item(0).getTextContent().trim();
        }
        return "";
    }

    public List<BlogPost> parseJsonFeed(String json) throws Exception {
        List<BlogPost> posts = new ArrayList<>();
        JsonNode root = objectMapper.readTree(json);
        if (root.isArray()) {
            for (JsonNode node : root) {
                BlogPost post = new BlogPost();
                post.link = node.path("link").asText("");
                JsonNode titleNode = node.path("title");
                post.title = titleNode.isObject() ? titleNode.path("rendered").asText("") : titleNode.asText("");
                post.guid = node.path("id").asText("");
                if (post.guid.isEmpty()) post.guid = node.path("date").asText("");
                if (post.guid.isEmpty()) post.guid = post.link;
                JsonNode excerptNode = node.path("excerpt");
                if (excerptNode.isObject()) {
                    post.content = excerptNode.path("rendered").asText("");
                } else {
                    JsonNode contentNode = node.path("content");
                    post.content = contentNode.isObject() ? contentNode.path("rendered").asText("") : contentNode.asText("");
                }
                posts.add(post);
            }
        }
        return posts;
    }
}
