package com.nadia.plugin.cdp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Service managing Chrome DevTools Protocol (CDP) WebSocket connections, remote browser automation,
 * console log capture, and DOM element interactions.
 * <p>
 * Automatically attempts connection to Chrome remote debugging port (9222), spawning a headless Chrome process
 * if one is not already running. Provides synchronous and asynchronous CDP command execution.
 * Connection establishment is {@code synchronized}, while in-flight requests, console logs, and cached
 * interactable elements use thread-safe collections to coordinate with the WebSocket listener thread.
 * </p>
 */
public class ChromeDevToolsService {

    /** Logger for CDP connection lifecycle, browser process startup, and protocol errors. */
    private static final Logger logger = LoggerFactory.getLogger(ChromeDevToolsService.class);
    
    /** Shared HTTP and WebSocket client used to query Chrome's debugging endpoint and connect to CDP. */
    private final HttpClient httpClient = HttpClient.newHttpClient();
    /** Active CDP WebSocket connection, or {@code null} when disconnected. */
    private WebSocket webSocket;
    /** Indicates whether the CDP WebSocket connection is currently active. */
    private boolean isConnected = false;
    /** Monotonic sequence generator for JSON-RPC command IDs. */
    private final AtomicLong idGenerator = new AtomicLong(1);
    /** Map of pending CDP command IDs to futures awaiting their raw JSON response payloads. */
    private final Map<Long, CompletableFuture<String>> pendingRequests = new ConcurrentHashMap<>();
    /** Thread-safe list of captured browser console messages and uncaught runtime exceptions. */
    private final List<String> consoleLogs = Collections.synchronizedList(new ArrayList<>());
    /** Thread-safe cache of interactable DOM/accessibility elements keyed by element identifier or selector. */
    private final Map<String, JsonNode> interactableElements = new ConcurrentHashMap<>();
    /** Jackson mapper used to serialize CDP command requests and parse incoming JSON-RPC messages. */
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** Optional future completed when a {@code Page.loadEventFired} event arrives, or {@code null} if idle. */
    private CompletableFuture<Void> loadFuture = null;

    /**
     * Ensures an active WebSocket connection to Chrome's remote debugging port (9222),
     * launching a headless Chrome process if necessary.
     *
     * @throws RuntimeException if connection cannot be established after spawning Chrome and exhausting retries
     * @throws Exception if querying or connecting to the Chrome debugging endpoint fails unexpectedly
     */
    public synchronized void ensureChromeConnected() throws Exception {
        // Fast-path when an active WebSocket session is already open
        if (webSocket != null && isConnected) {
            return;
        }

        try {
            queryAndConnect();
            return;
        } catch (Exception e) {
            logger.info("Chrome remote debugging not found on port 9222. Attempting to start Chrome...");
        }

        // No active debugger found; launch headless Chrome and poll until port 9222 accepts connections
        startChromeProcess();

        // Poll /json/list up to 15 times (12 seconds total) while Chrome binds its debugging port
        for (int i = 0; i < 15; i++) {
            try {
                Thread.sleep(800);
                queryAndConnect();
                return;
            } catch (Exception e) {
                // Retry while Chrome finishes initializing its remote debugging port
            }
        }
        throw new RuntimeException("Could not connect to Chrome remote debugging port 9222. Please start Chrome with --remote-debugging-port=9222.");
    }

    /**
     * Queries Chrome's HTTP debugging target list on port 9222 to resolve a WebSocket debugger URL,
     * creating a new tab if no targets exist, and opens the CDP WebSocket connection.
     *
     * @throws RuntimeException if no valid WebSocket debugger URL is returned by Chrome
     * @throws Exception if the HTTP query, JSON parsing, or WebSocket connection fails
     */
    private void queryAndConnect() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:9222/json/list"))
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        JsonNode root = objectMapper.readTree(response.body());
        String wsUrl = null;

        if (root.isArray() && root.size() > 0) {
            // Prefer a standard "page" target over background/extension targets
            for (JsonNode target : root) {
                if ("page".equals(target.get("type").asText())) {
                    wsUrl = target.get("webSocketDebuggerUrl").asText();
                    break;
                }
            }
            // Fall back to the first target if no explicit page target was listed
            if (wsUrl == null) {
                wsUrl = root.get(0).get("webSocketDebuggerUrl").asText();
            }
        } else {
            // Open a blank tab when Chrome is running with zero open targets
            HttpRequest newTabReq = HttpRequest.newBuilder()
                    .uri(URI.create("http://localhost:9222/json/new"))
                    .PUT(HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<String> newTabRes = httpClient.send(newTabReq, HttpResponse.BodyHandlers.ofString());
            JsonNode newTabNode = objectMapper.readTree(newTabRes.body());
            wsUrl = newTabNode.get("webSocketDebuggerUrl").asText();
        }

        if (wsUrl == null || wsUrl.isEmpty()) {
            throw new RuntimeException("Debugger URL not found.");
        }

        connectWebSocket(wsUrl);
    }

    /**
     * Connects to the given CDP WebSocket debugger URL, registers message/error listeners,
     * and enables the Runtime, Accessibility, and Page CDP domains.
     *
     * @param wsUrl the WebSocket debugger URL for the target Chrome page
     * @throws Exception if the WebSocket handshake times out or enabling required CDP domains fails
     */
    private void connectWebSocket(String wsUrl) throws Exception {
        this.webSocket = httpClient.newWebSocketBuilder()
                .buildAsync(URI.create(wsUrl), new WebSocket.Listener() {
                    /** Accumulates fragmented WebSocket text frames until the final frame arrives. */
                    private final StringBuilder messageBuffer = new StringBuilder();

                    /**
                     * Buffers incoming WebSocket text frames and dispatches complete JSON-RPC messages.
                     *
                     * @param ws   the WebSocket receiving the frame
                     * @param data the text payload fragment
                     * @param last {@code true} if this is the final fragment of the message
                     * @return {@code null} to indicate synchronous completion of frame handling
                     */
                    @Override
                    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                        messageBuffer.append(data);
                        if (last) {
                            // Dispatch only after all fragments of the CDP JSON message have arrived
                            String fullMessage = messageBuffer.toString();
                            messageBuffer.setLength(0);
                            handleIncomingMessage(fullMessage);
                        }
                        // Request the next frame to sustain WebSocket backpressure flow control
                        ws.request(1);
                        return null;
                    }

                    /**
                     * Marks the CDP connection inactive when an unrecoverable WebSocket error occurs.
                     *
                     * @param ws    the WebSocket that encountered the error
                     * @param error the cause of the WebSocket failure
                     */
                    @Override
                    public void onError(WebSocket ws, Throwable error) {
                        logger.error("WebSocket CDP connection error: ", error);
                        isConnected = false;
                    }
                }).get(10, TimeUnit.SECONDS);

        this.isConnected = true;
        
        // Enable CDP domains needed for console capture, accessibility tree queries, and page load events
        sendCommandSync("Runtime.enable", null);
        sendCommandSync("Accessibility.enable", null);
        sendCommandSync("Page.enable", null);
    }

    /**
     * Parses an incoming CDP JSON-RPC payload and routes it either to a waiting command future
     * (when {@code id} is present) or to the appropriate browser event handler (when {@code method} is present).
     *
     * @param msg the raw JSON message received from Chrome over WebSocket
     */
    private void handleIncomingMessage(String msg) {
        try {
            JsonNode root = objectMapper.readTree(msg);
            if (root.has("id")) {
                // Correlate command response with its awaiting CompletableFuture
                long id = root.get("id").asLong();
                CompletableFuture<String> future = pendingRequests.remove(id);
                if (future != null) {
                    future.complete(msg);
                }
            } else if (root.has("method")) {
                // Dispatch asynchronous CDP domain events
                String method = root.get("method").asText();
                if ("Runtime.consoleAPICalled".equals(method)) {
                    JsonNode params = root.get("params");
                    String type = params.get("type").asText();
                    JsonNode args = params.get("args");
                    String logText = "";
                    if (args != null && args.isArray() && args.size() > 0) {
                        // Prefer primitive "value" when available; fall back to raw JSON for objects
                        logText = args.get(0).get("value") != null ? args.get(0).get("value").asText() : args.get(0).toString();
                    }
                    consoleLogs.add("[" + type.toUpperCase() + "] " + logText);
                } else if ("Runtime.exceptionThrown".equals(method)) {
                    JsonNode params = root.get("params");
                    JsonNode details = params.get("exceptionDetails");
                    String text = details.get("text").asText();
                    if (details.has("exception")) {
                        text += " " + details.get("exception").get("description").asText();
                    }
                    consoleLogs.add("[EXCEPTION] " + text);
                } else if ("Page.loadEventFired".equals(method)) {
                    // Signal any caller awaiting page load completion
                    if (loadFuture != null) {
                        loadFuture.complete(null);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("Error processing CDP WebSocket message: " + msg, e);
        }
    }

    /**
     * Searches standard OS-specific installation directories for Chrome or Chromium
     * and launches it as a headless process with remote debugging enabled on port 9222.
     */
    private void startChromeProcess() {
        String os = System.getProperty("os.name", "").toLowerCase();
        List<String> paths = new ArrayList<>();

        // Build candidate executable paths based on host OS conventions
        if (os.contains("win")) {
            paths.add("C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe");
            paths.add("C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe");
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null) {
                paths.add(localAppData + "\\Google\\Chrome\\Application\\chrome.exe");
            }
        } else if (os.contains("mac")) {
            paths.add("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
            paths.add("/Applications/Chromium.app/Contents/MacOS/Chromium");
        } else {
            paths.add("/usr/bin/google-chrome");
            paths.add("/usr/bin/google-chrome-stable");
            paths.add("/usr/bin/chromium");
            paths.add("/usr/bin/chromium-browser");
            paths.add("/snap/bin/chromium");
        }

        // Select the first candidate executable that exists on disk
        String chromePath = null;
        for (String path : paths) {
            if (new File(path).exists()) {
                chromePath = path;
                break;
            }
        }

        if (chromePath == null) {
            logger.warn("Could not find Chrome or Chromium executable in standard system directories for OS: {}", os);
            return;
        }

        try {
            // Launch headless Chrome; --no-sandbox and --disable-dev-shm-usage improve compatibility in containers
            ProcessBuilder pb = new ProcessBuilder(
                chromePath,
                "--remote-debugging-port=9222",
                "--headless=new",
                "--disable-gpu",
                "--no-sandbox",
                "--disable-dev-shm-usage"
            );
            pb.start();
            logger.info("Launched Chrome remote debugger process successfully.");
        } catch (Exception e) {
            logger.error("Failed to launch Chrome: ", e);
        }
    }

    /**
     * Sends an asynchronous CDP command with parameters over WebSocket.
     *
     * @param method the CDP method name (e.g. {@code "Page.navigate"})
     * @param params the method parameters map
     * @return future completing with the raw JSON response string (or exceptionally if sending fails)
     */
    public CompletableFuture<String> sendCommand(String method, Map<String, Object> params) {
        long id = idGenerator.getAndIncrement();
        Map<String, Object> request = new HashMap<>();
        request.put("id", id);
        request.put("method", method);
        request.put("params", params != null ? params : new HashMap<>());

        // Register future before sending so fast responses cannot arrive before pendingRequests is populated
        CompletableFuture<String> future = new CompletableFuture<>();
        pendingRequests.put(id, future);

        try {
            String json = objectMapper.writeValueAsString(request);
            webSocket.sendText(json, true);
        } catch (Exception e) {
            // Clean up pending entry so failed sends do not leak futures
            pendingRequests.remove(id);
            future.completeExceptionally(e);
        }
        return future;
    }

    /**
     * Sends a synchronous CDP command and parses the response into a {@link JsonNode}.
     *
     * @param method the CDP method name
     * @param params the method parameters map
     * @return the parsed JSON response root node
     * @throws Exception if sending, waiting (timeout after 10 seconds), or JSON parsing fails
     */
    public JsonNode sendCommandSync(String method, Map<String, Object> params) throws Exception {
        CompletableFuture<String> future = sendCommand(method, params);
        String response = future.get(10, TimeUnit.SECONDS);
        return objectMapper.readTree(response);
    }

    /**
     * Verifies that the CDP connection is active, throwing {@link IllegalStateException} if not.
     *
     * @throws IllegalStateException if CDP connection cannot be established
     */
    public void checkCdpActive() {
        try {
            ensureChromeConnected();
        } catch (Exception e) {
            throw new IllegalStateException("CDP or debugging tools are not active. Live debugger is not attached.", e);
        }
    }

    /**
     * Returns the cached map of interactable accessibility tree elements.
     *
     * @return thread-safe map of selector/ID keys to interactable element JSON nodes
     */
    public Map<String, JsonNode> getInteractableElements() {
        return interactableElements;
    }

    /**
     * Returns the list of recorded browser console log messages.
     *
     * @return thread-safe list of formatted console log strings
     */
    public List<String> getConsoleLogs() {
        return consoleLogs;
    }

    /**
     * Sets the future to be completed when a {@code Page.loadEventFired} CDP event is received.
     *
     * @param loadFuture the completable future for page load, or {@code null} to clear it
     */
    public void setLoadFuture(CompletableFuture<Void> loadFuture) {
        this.loadFuture = loadFuture;
    }

    /**
     * Resolves a backend DOM node ID to a runtime object ID for JavaScript function execution.
     *
     * @param backendNodeId the backend node ID
     * @return the resolved remote object ID
     * @throws RuntimeException if Chrome does not return a valid {@code objectId}
     * @throws Exception if the CDP command fails
     */
    public String resolveNodeToObjectId(int backendNodeId) throws Exception {
        Map<String, Object> params = Map.of("backendNodeId", backendNodeId);
        JsonNode response = sendCommandSync("DOM.resolveNode", params);
        JsonNode objectNode = response.get("result").get("object");
        // Ensure Chrome returned a valid remote object reference before dereferencing objectId
        if (objectNode == null || !objectNode.has("objectId")) {
            throw new RuntimeException("Failed to resolve backend DOM node ID.");
        }
        return objectNode.get("objectId").asText();
    }

    /**
     * Calls a JavaScript function declaration on a specific remote runtime object using {@code Runtime.callFunctionOn}.
     *
     * @param objectId            the remote object ID
     * @param functionDeclaration JavaScript function string (e.g. {@code "function() { this.click(); }"})
     * @throws Exception if invocation fails
     */
    public void callFunctionOnObject(String objectId, String functionDeclaration) throws Exception {
        Map<String, Object> params = Map.of(
            "objectId", objectId,
            "functionDeclaration", functionDeclaration
        );
        sendCommandSync("Runtime.callFunctionOn", params);
    }

    /**
     * Calls a JavaScript function declaration on a specific remote runtime object with a single string argument.
     *
     * @param objectId            the remote object ID
     * @param functionDeclaration JavaScript function string
     * @param argVal              the string argument value passed as the first function parameter
     * @throws Exception if CDP invocation fails
     */
    public void callFunctionOnObjectWithArg(String objectId, String functionDeclaration, String argVal) throws Exception {
        Map<String, Object> params = Map.of(
            "objectId", objectId,
            "functionDeclaration", functionDeclaration,
            "arguments", List.of(Map.of("value", argVal))
        );
        sendCommandSync("Runtime.callFunctionOn", params);
    }

    /**
     * Releases a remote runtime object to prevent memory leaks in Chrome.
     * Failures are ignored since the session may already be closed or the object garbage-collected.
     *
     * @param objectId the remote object ID to release
     */
    public void releaseObject(String objectId) {
        try {
            sendCommandSync("Runtime.releaseObject", Map.of("objectId", objectId));
        } catch (Exception e) {
            // Best-effort cleanup; ignore if the remote object or session is already gone
        }
    }
    public void close() { try { if (webSocket != null) { webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "shutdown"); } } catch (Exception ignored) {} isConnected = false; }
}
