package com.nadia.plugin.cdp;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.app.plugin.api.NadiaToolExtension;
import org.pf4j.Extension;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.annotation.NadiaTool;
import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Spring AI Tool suite implementing a Chrome DevTools Protocol (CDP) browser automation toolbox.
 * <p>
 * Provides cognitive agents with accessibility tree snapshots ({@code @e1}, {@code @e2}), click/type interactions,
 * keyboard presses, scrolling, screenshot vision capture, JavaScript console log inspection, raw CDP command dispatching,
 * and web search/scrape fallbacks.
 * </p>
 */
@Extension
public class ChromeDevToolsToolbox implements NadiaToolExtension {
    private final NadiaPluginContext pluginContext;

    /** Regex pattern matching DuckDuckGo HTML result snippet anchor tags. */
    private static final Pattern DDG_SNIPPET_PATTERN = Pattern.compile(
            "<a class=\"result__snippet\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    /** Regex pattern matching DuckDuckGo HTML result title anchors and href URLs. */
    private static final Pattern DDG_TITLE_PATTERN = Pattern.compile(
            "<a class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    /** Regex pattern matching generic HTML tags to strip during text extraction. */
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]*>");
    /** Regex pattern stripping non-content HTML blocks (scripts, styles, nav, headers/footers) prior to scraping. */
    private static final Pattern HTML_BLOCK_STRIP_PATTERN = Pattern.compile(
            "(?is)<(script|style|head|nav|footer|header|noscript)\\b[^>]*>.*?</\\1>");
    /** Regex pattern collapsing runs of whitespace into single spaces. */
    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");

    /** Service managing the WebSocket Chrome DevTools Protocol connection and element map. */
    private final ChromeDevToolsService cdpService;
    /** Jackson object mapper for parsing raw CDP JSON parameters and formatting responses. */
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** Shared HTTP client used for web search and page-scraping fallbacks. */
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(java.time.Duration.ofSeconds(10))
            .build();

    /**
     * Constructs a new {@code ChromeDevToolsToolbox} with the CDP connection service.
     *
     * @param cdpService the Chrome DevTools Protocol service
     */
    public ChromeDevToolsToolbox() { this((NadiaPluginContext) null); }
    public ChromeDevToolsToolbox(NadiaPluginContext context) { this.pluginContext = context; this.cdpService = ChromeDevToolsRuntime.getOrCreate(context).getCdpService(); }
    public ChromeDevToolsToolbox(ChromeDevToolsService cdpService) { this.pluginContext = null; this.cdpService = cdpService; }

    /**
     * Navigates to a specific URL and initializes the page session.
     *
     * @param url the destination web address
     * @return JSON response detailing navigation result
     */
    @NadiaTool(name = "browser_navigate", description = "Navigates to a specific URL and initializes the page session.")
    public String browserNavigate(String url) {
        try {
            cdpService.ensureChromeConnected();
            // Default bare hostnames/paths to HTTPS before issuing CDP navigation
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                url = "https://" + url;
            }

            // Register the page-load future before navigating so fast load events are not missed
            CompletableFuture<Void> future = new CompletableFuture<>();
            cdpService.setLoadFuture(future);

            cdpService.sendCommandSync("Page.navigate", Map.of("url", url));

            try {
                // Wait up to 15s for Page.loadEventFired; proceed on timeout for SPAs/slow assets
                future.get(15, TimeUnit.SECONDS);
            } catch (Exception e) {
                // Continue on timeout
            }

            // Invalidate element references from the previous page
            cdpService.getInteractableElements().clear();
            return "{\"success\": true, \"message\": \"Navigated successfully to " + url + "\"}";
        } catch (Exception e) {
            return "{\"error\": \"Navigation failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Captures a structured, text-based snapshot of the accessibility tree,
     * assigning reference IDs (such as @e1, @e2) to interactable page elements.
     *
     * @return text-based accessibility tree hierarchy with reference IDs
     */
    @NadiaTool(name = "browser_snapshot", description = "Captures a structured, text-based snapshot of the accessibility tree, assigning reference IDs (such as @e1, @e2) to interactable page elements.")
    public String browserSnapshot() {
        try {
            cdpService.ensureChromeConnected();
            JsonNode result = cdpService.sendCommandSync("Accessibility.getFullAXTree", null);
            JsonNode nodes = result.get("result").get("nodes");
            if (nodes == null || !nodes.isArray()) {
                return "Accessibility tree elements not found.";
            }

            // Index all AX nodes by nodeId for O(1) child lookup during tree traversal
            Map<String, JsonNode> nodesMap = new HashMap<>();
            for (JsonNode n : nodes) {
                if (n.has("nodeId")) {
                    nodesMap.put(n.get("nodeId").asText(), n);
                }
            }

            // Reset cached element map so @eN references correspond to this fresh snapshot
            cdpService.getInteractableElements().clear();
            StringBuilder sb = new StringBuilder();
            sb.append("=== Browser Accessibility Snapshot ===\n");

            // Locate the WebArea root node; fall back to the first node if absent
            String rootNodeId = null;
            for (JsonNode n : nodes) {
                if (n.has("role") && n.get("role").has("value") && "WebArea".equals(n.get("role").get("value").asText())) {
                    rootNodeId = n.get("nodeId").asText();
                    break;
                }
            }
            if (rootNodeId == null && nodes.size() > 0) {
                rootNodeId = nodes.get(0).get("nodeId").asText();
            }

            if (rootNodeId != null) {
                traverseAXTree(rootNodeId, nodesMap, sb, 0);
            }

            return sb.toString();
        } catch (Exception e) {
            return "Failed to capture accessibility snapshot: " + e.getMessage();
        }
    }

    /**
     * Recursively traverses the CDP accessibility tree, formatting named or interactable nodes
     * into an indented text hierarchy and registering interactable DOM nodes under sequential {@code @eN} IDs.
     *
     * @param nodeId   the current accessibility node identifier
     * @param nodesMap lookup map of all accessibility nodes keyed by {@code nodeId}
     * @param sb       output buffer accumulating the formatted snapshot lines
     * @param indent   current indentation depth in the rendered hierarchy
     */
    private void traverseAXTree(String nodeId, Map<String, JsonNode> nodesMap, StringBuilder sb, int indent) {
        JsonNode node = nodesMap.get(nodeId);
        if (node == null) return;

        // Skip ignored wrapper nodes without pruning their potentially visible descendants
        boolean ignored = node.has("ignored") && node.get("ignored").asBoolean();
        if (ignored) {
            if (node.has("childIds")) {
                for (JsonNode childId : node.get("childIds")) {
                    traverseAXTree(childId.asText(), nodesMap, sb, indent);
                }
            }
            return;
        }

        String role = "";
        if (node.has("role") && node.get("role").has("value")) {
            role = node.get("role").get("value").asText();
        }

        String name = "";
        if (node.has("name") && node.get("name").has("value")) {
            name = node.get("name").get("value").asText();
        }

        // Assign sequential @eN reference IDs only to interactable nodes backed by a DOM node
        boolean isInteractable = isInteractableRole(role);
        String refId = "";
        if (isInteractable && node.has("backendDOMNodeId")) {
            int idNum = cdpService.getInteractableElements().size() + 1;
            refId = "@e" + idNum;
            cdpService.getInteractableElements().put(refId, node);
        }

        // Only emit lines for interactable controls or nodes with an accessible name
        if (isInteractable || !name.isEmpty()) {
            sb.append("  ".repeat(indent));
            if (!refId.isEmpty()) {
                sb.append(refId).append(" ");
            }
            sb.append("[").append(role).append("]");
            if (!name.isEmpty()) {
                sb.append(" \"").append(name).append("\"");
            }
            sb.append("\n");
            indent++;
        }

        if (node.has("childIds")) {
            for (JsonNode childId : node.get("childIds")) {
                traverseAXTree(childId.asText(), nodesMap, sb, indent);
            }
        }
    }

    /**
     * Determines whether an ARIA/accessibility role represents a user-interactable control.
     *
     * @param role the accessibility role name (e.g., {@code button}, {@code textbox}, {@code link})
     * @return {@code true} if elements with this role should receive an {@code @eN} reference ID
     */
    private boolean isInteractableRole(String role) {
        if (role == null) return false;
        String r = role.toLowerCase();
        return r.contains("button") || r.contains("link") || r.contains("textbox") ||
               r.contains("combobox") || r.contains("checkbox") || r.contains("searchbox") ||
               r.contains("input") || r.contains("select") || r.contains("radio") ||
               r.contains("tab") || r.contains("menuitem");
    }

    /**
     * Clicks a specific element identified by its accessibility reference ID (e.g., @e5).
     *
     * @param referenceId the element reference ID
     * @return JSON response detailing success or failure
     */
    @NadiaTool(name = "browser_click", description = "Clicks a specific element identified by its reference ID (e.g., @e5).")
    public String browserClick(String referenceId) {
        try {
            cdpService.ensureChromeConnected();
            JsonNode node = cdpService.getInteractableElements().get(referenceId);
            if (node == null) {
                return "{\"error\": \"Invalid or expired reference ID: " + referenceId + "\"}";
            }
            int backendNodeId = node.get("backendDOMNodeId").asInt();
            String objectId = cdpService.resolveNodeToObjectId(backendNodeId);
            try {
                cdpService.callFunctionOnObject(objectId, "function() { this.focus(); this.click(); }");
            } finally {
                // Always release the remote CDP object wrapper to avoid leaking browser heap references
                cdpService.releaseObject(objectId);
            }
            return "{\"success\": true, \"message\": \"Clicked element " + referenceId + "\"}";
        } catch (Exception e) {
            return "{\"error\": \"Failed to click element: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Enters text into an input field designated by its accessibility reference ID.
     *
     * @param referenceId the element reference ID (e.g., @e2)
     * @param text        the text string to input
     * @return JSON response confirming text entry
     */
    @NadiaTool(name = "browser_type", description = "Enters text into an input field designated by its reference ID.")
    public String browserType(String referenceId, String text) {
        try {
            cdpService.ensureChromeConnected();
            JsonNode node = cdpService.getInteractableElements().get(referenceId);
            if (node == null) {
                return "{\"error\": \"Invalid or expired reference ID: " + referenceId + "\"}";
            }
            int backendNodeId = node.get("backendDOMNodeId").asInt();
            String objectId = cdpService.resolveNodeToObjectId(backendNodeId);
            try {
                // Dispatch bubbling input/change events so reactive frameworks (React/Vue/Angular) detect the update
                cdpService.callFunctionOnObjectWithArg(objectId,
                    "function(val) { this.focus(); this.value = val; this.dispatchEvent(new Event('input', { bubbles: true })); this.dispatchEvent(new Event('change', { bubbles: true })); }",
                    text
                );
            } finally {
                // Release remote object reference after script invocation
                cdpService.releaseObject(objectId);
            }
            return "{\"success\": true, \"message\": \"Entered text into element " + referenceId + "\"}";
        } catch (Exception e) {
            return "{\"error\": \"Failed to enter text: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Sends specific keyboard key presses (e.g., Enter, Tab, shortcuts) to interact with forms or interfaces.
     *
     * @param key the key name (e.g., Enter, Tab, Escape, Backspace, ArrowDown)
     * @return JSON response detailing keystroke delivery
     */
    @NadiaTool(name = "browser_press", description = "Sends specific keyboard key presses (e.g., Enter, Tab, shortcuts) to interact with forms or interfaces.")
    public String browserPress(String key) {
        try {
            cdpService.ensureChromeConnected();
            Map<String, Object> pressDown = Map.of(
                "type", "keyDown",
                "key", key,
                "code", key,
                "windowsVirtualKeyCode", getKeyCode(key)
            );
            cdpService.sendCommandSync("Input.dispatchKeyEvent", pressDown);

            Map<String, Object> pressUp = Map.of(
                "type", "keyUp",
                "key", key,
                "code", key,
                "windowsVirtualKeyCode", getKeyCode(key)
            );
            cdpService.sendCommandSync("Input.dispatchKeyEvent", pressUp);
            return "{\"success\": true, \"message\": \"Pressed key " + key + "\"}";
        } catch (Exception e) {
            return "{\"error\": \"Failed to press key: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Maps common symbolic key names to Windows virtual key codes expected by CDP {@code Input.dispatchKeyEvent}.
     *
     * @param key the key name (e.g., {@code Enter}, {@code Tab}, {@code Escape})
     * @return the corresponding Windows virtual key code, or {@code 0} if unmapped
     */
    private int getKeyCode(String key) {
        switch (key) {
            case "Enter": return 13;
            case "Tab": return 9;
            case "Escape": return 27;
            case "Space": return 32;
            case "Backspace": return 8;
            case "ArrowDown": return 40;
            case "ArrowUp": return 38;
            case "ArrowLeft": return 37;
            case "ArrowRight": return 39;
            default: return 0;
        }
    }

    /**
     * Scrolls up or down to bring off-screen elements into view.
     *
     * @param direction scroll direction ('up' or 'down')
     * @return JSON response detailing scroll action
     */
    @NadiaTool(name = "browser_scroll", description = "Scrolls up or down to bring off-screen elements into view.")
    public String browserScroll(String direction) {
        try {
            cdpService.ensureChromeConnected();
            String script = "window.scrollBy(0, 500);";
            if ("up".equalsIgnoreCase(direction)) {
                script = "window.scrollBy(0, -500);";
            }
            cdpService.sendCommandSync("Runtime.evaluate", Map.of("expression", script));
            return "{\"success\": true, \"message\": \"Scrolled " + direction + "\"}";
        } catch (Exception e) {
            return "{\"error\": \"Scroll failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Navigates backwards in the browser's session history.
     *
     * @return JSON response confirming back navigation
     */
    @NadiaTool(name = "browser_back", description = "Navigates backwards in the browser's session history.")
    public String browserBack() {
        try {
            cdpService.ensureChromeConnected();
            cdpService.sendCommandSync("Runtime.evaluate", Map.of("expression", "window.history.back();"));
            return "{\"success\": true, \"message\": \"Navigated back\"}";
        } catch (Exception e) {
            return "{\"error\": \"Failed to navigate back: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Captures visual screenshots for multimodal inspection (visual verification, CAPTCHAs, complex layouts).
     *
     * @return file URL pointing to the captured PNG screenshot
     */
    @NadiaTool(name = "browser_vision", description = "Captures visual screenshots for multimodal inspection (visual verification, CAPTCHAs, complex layouts).")
    public String browserVision() {
        try {
            cdpService.ensureChromeConnected();
            JsonNode result = cdpService.sendCommandSync("Page.captureScreenshot", Map.of("format", "png"));
            String base64Data = result.get("result").get("data").asText();

            File dirFile = new File((pluginContext != null && pluginContext.getNadiaHomeDir() != null ? pluginContext.getNadiaHomeDir().resolve("session").resolve("brain").toFile() : new File(System.getProperty("user.home"), ".nadia/session/brain")), "screenshots");
            if (!dirFile.exists()) {
                dirFile.mkdirs();
            }
            String filename = "screenshot_" + System.currentTimeMillis() + ".png";
            Path screenshotPath = dirFile.toPath().resolve(filename);
            byte[] bytes = Base64.getDecoder().decode(base64Data);
            Files.write(screenshotPath, bytes);

            return "Screenshot captured: file:///" + screenshotPath.toAbsolutePath().toString().replace("\\", "/");
        } catch (Exception e) {
            return "{\"error\": \"Screenshot failed: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Lists all image URLs and alt text on the active page for targeted extraction.
     *
     * @return JSON string array of image objects
     */
    @NadiaTool(name = "browser_get_images", description = "Lists all image URLs and alt text on the active page for targeted extraction.")
    public String browserGetImages() {
        try {
            cdpService.ensureChromeConnected();
            String script = "JSON.stringify(Array.from(document.querySelectorAll('img')).map(i => ({ src: i.src, alt: i.alt || '' })))";
            JsonNode result = cdpService.sendCommandSync("Runtime.evaluate", Map.of("expression", script, "returnByValue", true));
            JsonNode valNode = result.get("result").get("result").get("value");
            return valNode != null ? valNode.asText() : "[]";
        } catch (Exception e) {
            return "{\"error\": \"Failed to retrieve images: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Inspects runtime JavaScript error messages, console.log/warn/error traces, and uncaught exceptions.
     *
     * @return captured browser console log lines
     */
    @NadiaTool(name = "browser_console", description = "Inspects runtime JavaScript error messages, console.log/warn/error traces, and uncaught exceptions.")
    public String browserConsole() {
        // Synchronize against background CDP event listener appends
        synchronized (cdpService.getConsoleLogs()) {
            if (cdpService.getConsoleLogs().isEmpty()) {
                return "No console logs recorded.";
            }
            return String.join("\n", cdpService.getConsoleLogs());
        }
    }

    /**
     * Sends raw Chrome DevTools Protocol commands directly to the browser for low-level automation and introspection.
     *
     * @param method     the CDP method string (e.g., 'Network.getCookies', 'DOM.getDocument')
     * @param paramsJson JSON parameter payload
     * @return JSON CDP response
     */
    @NadiaTool(name = "browser_cdp", description = "Sends raw Chrome DevTools Protocol commands directly to the browser for low-level automation and introspection.")
    public String browserCdp(String method, String paramsJson) {
        try {
            cdpService.checkCdpActive();
            Map<String, Object> params = objectMapper.readValue(paramsJson, Map.class);
            JsonNode response = cdpService.sendCommandSync(method, params);
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(response);
        } catch (Exception e) {
            return "{\"error\": \"Failed to send raw CDP command: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Inspects, accepts, or dismisses active browser dialogs (e.g., alert(), confirm(), prompt(), beforeunload).
     *
     * @param accept     whether to accept (true) or dismiss (false) the dialog
     * @param promptText optional text to provide for prompt() dialogs
     * @return JSON response detailing dialog handling
     */
    @NadiaTool(name = "browser_dialog", description = "Inspects, accepts, or dismisses active browser dialogs (e.g., alert(), confirm(), prompt(), beforeunload) alongside frame trees.")
    public String browserDialog(boolean accept, String promptText) {
        try {
            cdpService.checkCdpActive();
            Map<String, Object> params = new HashMap<>();
            params.put("accept", accept);
            if (promptText != null && !promptText.isEmpty()) {
                params.put("promptText", promptText);
            }
            cdpService.sendCommandSync("Page.handleJavaScriptDialog", params);
            return "{\"success\": true, \"message\": \"Dialog handled\"}";
        } catch (Exception e) {
            return "{\"error\": \"Failed to handle browser dialog: " + e.getMessage() + "\"}";
        }
    }

    /**
     * Bundled within the toolset as a fast-lookup web search fallback.
     *
     * @param query search query terms
     * @return markdown search results with links and snippets
     */
    @NadiaTool(name = "web_search", description = "Bundled within the toolset as a fast-lookup fallback.")
    public String webSearchTool(String query) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://html.duckduckgo.com/html/?q=" + java.net.URLEncoder.encode(query, StandardCharsets.UTF_8)))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .GET()
                .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            String html = response.body();

            List<String> results = new ArrayList<>();
            Matcher snippetMatcher = DDG_SNIPPET_PATTERN.matcher(html);
            Matcher titleMatcher = DDG_TITLE_PATTERN.matcher(html);

            // Extract up to 5 DuckDuckGo results matching paired title and snippet anchors
            int count = 1;
            while (titleMatcher.find() && snippetMatcher.find() && count <= 5) {
                String link = titleMatcher.group(1);
                String title = HTML_TAG_PATTERN.matcher(titleMatcher.group(2)).replaceAll("").trim();
                String snippet = HTML_TAG_PATTERN.matcher(snippetMatcher.group(1)).replaceAll("").trim();

                // Unwrap DuckDuckGo redirect links (?uddg=...) to expose the direct destination URL
                if (link.startsWith("//duckduckgo.com/l/?uddg=")) {
                    String redirectUrl = link.substring(link.indexOf("uddg=") + 5);
                    redirectUrl = java.net.URLDecoder.decode(redirectUrl, StandardCharsets.UTF_8);
                    if (redirectUrl.contains("&")) {
                        redirectUrl = redirectUrl.substring(0, redirectUrl.indexOf("&"));
                    }
                    link = redirectUrl;
                }

                results.add(String.format("%d. **[%s](%s)**\n   %s", count, title, link, snippet));
                count++;
            }

            if (results.isEmpty()) {
                return "No search results found.";
            }
            return String.join("\n\n", results);
        } catch (Exception e) {
            return "Search failed: " + e.getMessage();
        }
    }

    /**
     * Fetches and extracts clean, readable text content from a specified URL.
     *
     * @param url the web page URL to scrape
     * @return cleaned text content stripped of HTML tags
     */
    @NadiaTool(name = "web_scrape", description = "Fetches and extracts clean, readable text content from a specified URL.")
    public String webScrapeTool(String url) {
        try {
            if (url == null || url.trim().isEmpty()) {
                return "{\"error\": \"URL parameter is required.\"}";
            }
            String targetUrl = url.trim();
            if (!targetUrl.startsWith("http://") && !targetUrl.startsWith("https://")) {
                targetUrl = "https://" + targetUrl;
            }
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(targetUrl))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                    .timeout(java.time.Duration.ofSeconds(15))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            String html = response.body();

            if (html == null || html.isEmpty()) {
                return "No content received from " + targetUrl;
            }

            // Clean HTML blocks/tags, decode common entities, and normalize whitespace
            String stripped = HTML_BLOCK_STRIP_PATTERN.matcher(html).replaceAll("");
            stripped = HTML_TAG_PATTERN.matcher(stripped).replaceAll(" ");
            stripped = stripped.replace("&nbsp;", " ")
                               .replace("&amp;", "&")
                               .replace("&lt;", "<")
                               .replace("&gt;", ">")
                               .replace("&quot;", "\"")
                               .replace("&#39;", "'");
            String text = WHITESPACE_PATTERN.matcher(stripped).replaceAll(" ").trim();

            // Cap returned content at 8,000 characters to protect agent context limits
            if (text.length() > 8000) {
                text = text.substring(0, 8000) + "\n\n... [Content truncated at 8000 characters]";
            }

            return text.isEmpty() ? "No extractable text content found on " + targetUrl : text;
        } catch (Exception e) {
            return "{\"error\": \"Scraping failed: " + e.getMessage() + "\"}";
        }
    }
}
