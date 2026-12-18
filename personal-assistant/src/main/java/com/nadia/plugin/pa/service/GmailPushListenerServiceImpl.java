package com.nadia.plugin.pa.service;

import com.nadia.app.plugin.api.NadiaPluginContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Background push service managing an outbound IMAP IDLE persistent TLS connection
 * to Gmail ({@code imap.gmail.com:993}) for real-time, zero-polling email event ingestion.
 * <p>
 * Operates behind firewalls by establishing a persistent outbound TLS socket, issuing the IMAP IDLE
 * command (RFC 2177), and reacting instantly to unsolicited {@code EXISTS} push notifications from the
 * mail server. When a new email arrives, parses envelope headers and publishes a {@link StaffArrayEvent}
 * to the Spring application bus for automatic processing by the Personal Assistant persona.
 * </p>
 * <p>
 * Lifecycle &amp; Threading: initialized via {@link #init()} ({@code @PostConstruct}) when enabled,
 * terminated via {@link #shutdown()} ({@code @PreDestroy}), and executes its connection/IDLE loop on
 * a dedicated virtual thread with synchronized {@link #start()} and {@link #stop()} transitions and
 * exponential reconnection backoff.
 * </p>
 */
public class GmailPushListenerServiceImpl implements GmailPushListenerService {

    /** SLF4J logger for IMAP connection, IDLE lifecycle, and incoming email notifications. */
    private static final Logger logger = LoggerFactory.getLogger(GmailPushListenerService.class);

    /** Default Gmail IMAP hostname used when {@code gmail.imap.host} is not overridden. */
    private static final String DEFAULT_HOST = "imap.gmail.com";

    /** Default Gmail IMAPS TLS port used when {@code gmail.imap.port} is not overridden. */
    private static final int DEFAULT_PORT = 993;

    /** Regex matching unsolicited IMAP {@code * <n> EXISTS} server push lines indicating new messages. */
    private static final Pattern EXISTS_PATTERN = Pattern.compile("^\\*\\s+(\\d+)\\s+EXISTS", Pattern.CASE_INSENSITIVE);

    /** Regex extracting the {@code From} header value from an IMAP envelope fetch response. */
    private static final Pattern FROM_PATTERN = Pattern.compile("^From:\\s*(.*)$", Pattern.CASE_INSENSITIVE);

    /** Regex extracting the {@code Subject} header value from an IMAP envelope fetch response. */
    private static final Pattern SUBJECT_PATTERN = Pattern.compile("^Subject:\\s*(.*)$", Pattern.CASE_INSENSITIVE);

    /** Spring event publisher used to dispatch {@link StaffArrayEvent} notifications on new mail. */
    private final NadiaPluginContext pluginContext;

    /** Optional Spring environment supplying IMAP host, port, enablement flag, and credentials. */
    

    /** Atomic flag controlling the lifetime of the connection and IDLE loops. */
    private final AtomicBoolean running = new AtomicBoolean(false);

    /** Monotonic counter generating unique IMAP command tags (e.g. {@code A101}) for response matching. */
    private final AtomicInteger tagCounter = new AtomicInteger(100);

    /** Virtual thread running {@link #runConnectionLoop()} while the listener is active. */
    private Thread listenerThread;

    /** Active TLS socket connected to the Gmail IMAP server, or {@code null} when disconnected. */
    private SSLSocket activeSocket;

    /** UTF-8 line writer bound to {@link #activeSocket} for issuing IMAP commands. */
    private PrintWriter socketWriter;

    /** UTF-8 line reader bound to {@link #activeSocket} for reading IMAP server responses and push updates. */
    private BufferedReader socketReader;

    /**
     * Constructs a new {@code GmailPushListenerService} with application event publisher and environment.
     *
     * @param eventPublisher the Spring application event publisher for dispatching staff array events
     * @param environment    the Spring environment for reading configuration properties
     */
    public GmailPushListenerServiceImpl(NadiaPluginContext pluginContext, GoogleDriveService driveService) {
        this.pluginContext = pluginContext;
    }
    private String getProp(String key, String def) { return pluginContext != null ? pluginContext.getProperty(key, def) : def; } private int getProp(String key, Class<Integer> type, int def) { try { String v = getProp(key, String.valueOf(def)); return (v != null && !v.isBlank()) ? Integer.parseInt(v.trim()) : def; } catch (Exception e) { return def; } }

    /**
     * Lifecycle initialization method; automatically starts the IMAP IDLE push listener if enabled.
     */
    @Override
        public void init() {
        if (isPushEnabled()) {
            logger.info("[GmailPushListenerService] Gmail push listener is enabled. Starting IMAP IDLE listener thread...");
            start();
        } else {
            logger.info("[GmailPushListenerService] Gmail push listener is disabled or unconfigured.");
        }
    }

    /**
     * Gracefully stops the listener and closes active TLS socket connections during application shutdown.
     */
    @Override
        public void shutdown() {
        stop();
    }

    /**
     * Starts the background IMAP IDLE push listener thread.
     */
    @Override
    public synchronized void start() {
        if (running.compareAndSet(false, true)) {
            listenerThread = Thread.ofVirtual().name("gmail-imap-idle-listener").start(this::runConnectionLoop);
            logger.info("[GmailPushListenerService] IMAP IDLE push listener started on virtual thread.");
        }
    }

    /**
     * Stops the background IMAP IDLE push listener thread and disconnects the active socket.
     */
    @Override
    public synchronized void stop() {
        if (running.compareAndSet(true, false)) {
            logger.info("[GmailPushListenerService] Stopping IMAP IDLE push listener...");
            // Close socket before interrupting so any blocking socket read unblocks immediately
            closeSocket();
            if (listenerThread != null) {
                listenerThread.interrupt();
            }
        }
    }

    /**
     * Checks if the IMAP IDLE push listener is actively running.
     *
     * @return {@code true} if running; {@code false} otherwise
     */
    @Override
    public boolean isRunning() {
        return running.get();
    }

    /**
     * Evaluates configuration settings to determine if Gmail push listening is enabled and configured.
     *
     * @return {@code true} if enabled and credentials are present; {@code false} otherwise
     */
    @Override
    public boolean isPushEnabled() {
        if (pluginContext == null) {
            return false;
        }
        boolean enabled = Boolean.parseBoolean(getProp("gmail.push.enabled", "false"));
        String user = getUsername();
        String pass = getPassword();
        return enabled && user != null && !user.isBlank() && pass != null && !pass.isBlank();
    }

    /**
     * Main connection lifecycle loop managing connection establishment, IDLE cycling, and reconnection backoff.
     */
    private void runConnectionLoop() {
        long backoffMs = 5000L;
        while (running.get()) {
            try {
                connectAndAuthenticate();
                backoffMs = 5000L; // Reset backoff on successful connection
                enterIdleLoop();
            } catch (InterruptedException ie) {
                logger.info("[GmailPushListenerService] Listener interrupted. Exiting connection loop.");
                break;
            } catch (Exception e) {
                // Suppress reconnect warnings/delays when failure is caused by intentional shutdown
                if (!running.get()) {
                    break;
                }
                logger.warn("[GmailPushListenerService] IMAP IDLE connection dropped or failed: {}. Reconnecting in {} ms...",
                        e.getMessage(), backoffMs);
                closeSocket();
                try {
                    Thread.sleep(backoffMs);
                    backoffMs = Math.min(backoffMs * 2, 60000L); // Exponential backoff up to 1 minute
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        closeSocket();
        logger.info("[GmailPushListenerService] Connection loop terminated.");
    }

    /**
     * Establishes an outbound TLS socket connection to Gmail IMAP and authenticates using configured credentials.
     *
     * @throws Exception if socket creation, handshake, or authentication fails
     */
    private void connectAndAuthenticate() throws Exception {
        String host = getProp("gmail.imap.host", DEFAULT_HOST);
        int port = getProp("gmail.imap.port", Integer.class, DEFAULT_PORT);
        String user = getUsername();
        String pass = getPassword();

        if (user == null || pass == null || user.isBlank() || pass.isBlank()) {
            throw new IllegalStateException("Gmail username or password not configured in environment settings.");
        }

        logger.info("[GmailPushListenerService] Connecting outbound to {}:{} (TLS)...", host, port);
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        activeSocket = (SSLSocket) factory.createSocket(host, port);
        // Set 30-minute read timeout (longer than the 20-minute IDLE refresh interval)
        activeSocket.setSoTimeout(1800000); // 30 minutes socket read timeout

        socketWriter = new PrintWriter(new OutputStreamWriter(activeSocket.getOutputStream(), StandardCharsets.UTF_8), true);
        socketReader = new BufferedReader(new InputStreamReader(activeSocket.getInputStream(), StandardCharsets.UTF_8));

        // Read server greeting
        String greeting = socketReader.readLine();
        logger.debug("[GmailPushListenerService] Server greeting: {}", greeting);

        // Authenticate with a unique tagged LOGIN command
        String loginTag = "A" + tagCounter.incrementAndGet();
        socketWriter.println(loginTag + " LOGIN " + quoteString(user) + " " + quoteString(pass));
        String loginResp = readUntilTag(loginTag);
        if (!loginResp.toUpperCase().contains("OK")) {
            throw new IllegalStateException("IMAP authentication failed: " + loginResp);
        }

        // Select INBOX
        String selectTag = "A" + tagCounter.incrementAndGet();
        socketWriter.println(selectTag + " SELECT INBOX");
        String selectResp = readUntilTag(selectTag);
        if (!selectResp.toUpperCase().contains("OK")) {
            throw new IllegalStateException("IMAP SELECT INBOX failed: " + selectResp);
        }

        logger.info("[GmailPushListenerService] Successfully authenticated and selected INBOX for {}", user);
    }

    /**
     * Enters the IMAP IDLE state and listens for incoming server updates and new message notifications.
     *
     * @throws Exception if an I/O error or timeout occurs during the IDLE session
     */
    private void enterIdleLoop() throws Exception {
        long lastKeepAlive = System.currentTimeMillis();
        long keepAliveIntervalMs = 1200000L; // 20 minutes keep-alive refresh

        while (running.get()) {
            String idleTag = "A" + tagCounter.incrementAndGet();
            socketWriter.println(idleTag + " IDLE");
            String idleAck = socketReader.readLine();

            // RFC 2177 requires a '+' continuation response before the server enters IDLE mode
            if (idleAck == null || !idleAck.startsWith("+")) {
                throw new IllegalStateException("Server did not accept IDLE command: " + idleAck);
            }

            logger.debug("[GmailPushListenerService] Entered IDLE state. Awaiting incoming email notifications...");

            boolean inIdle = true;
            while (inIdle && running.get()) {
                // Refresh IDLE every 20 minutes to prevent Gmail/NAT from dropping the idle connection (RFC 2177 recommends <29 min)
                if (System.currentTimeMillis() - lastKeepAlive > keepAliveIntervalMs) {
                    logger.debug("[GmailPushListenerService] Refreshing 20-minute IMAP IDLE keep-alive session...");
                    socketWriter.println("DONE");
                    readUntilTag(idleTag);
                    lastKeepAlive = System.currentTimeMillis();
                    inIdle = false;
                    break;
                }

                // Poll ready() briefly so keep-alive timers and shutdown flags are checked without blocking 30 minutes
                if (!socketReader.ready()) {
                    Thread.sleep(500);
                    continue;
                }

                String line = socketReader.readLine();
                if (line == null) {
                    throw new IllegalStateException("Server closed connection during IDLE.");
                }

                logger.debug("[GmailPushListenerService] Server notification: {}", line);
                Matcher existsMatcher = EXISTS_PATTERN.matcher(line.trim());
                if (existsMatcher.find()) {
                    String msgNum = existsMatcher.group(1);
                    logger.info("[GmailPushListenerService] New email push notification received (Message #{})", msgNum);

                    // Terminate IDLE with DONE before issuing FETCH, as IMAP forbids other commands mid-IDLE
                    socketWriter.println("DONE");
                    readUntilTag(idleTag);
                    inIdle = false;

                    fetchAndDispatchNewMessage(msgNum);
                }
            }
        }
    }

    /**
     * Fetches message headers for the specified message number and publishes a staff array event.
     *
     * @param msgNum the message sequence number reported by EXISTS
     */
    private void fetchAndDispatchNewMessage(String msgNum) {
        try {
            String fetchTag = "A" + tagCounter.incrementAndGet();
            // Use BODY.PEEK so reading envelope headers does not implicitly mark the message as \Seen
            socketWriter.println(fetchTag + " FETCH " + msgNum + " (BODY.PEEK[HEADER.FIELDS (FROM SUBJECT DATE)])");

            String sender = "Unknown Sender";
            String subject = "No Subject";
            String line;

            while ((line = socketReader.readLine()) != null) {
                // Stop reading once the server sends the tagged completion line for this FETCH
                if (line.startsWith(fetchTag + " ")) {
                    break;
                }
                Matcher fromMatcher = FROM_PATTERN.matcher(line);
                if (fromMatcher.matches()) {
                    sender = fromMatcher.group(1).trim();
                }
                Matcher subjMatcher = SUBJECT_PATTERN.matcher(line);
                if (subjMatcher.matches()) {
                    subject = subjMatcher.group(1).trim();
                }
            }

            logger.info("[GmailPushListenerService] Ingested new email: From='{}', Subject='{}'", sender, subject);

            // Elevate urgent/VIP messages so downstream routing can prioritize them
            boolean isVip = isVipSenderOrSubject(sender, subject);
            String eventSubtype = isVip ? "vip_received" : "new_email";

            if (pluginContext != null) {
                pluginContext.publishEvent("email", eventSubtype, sender, subject);
            }
        } catch (Exception e) {
            logger.warn("[GmailPushListenerService] Failed to fetch envelope headers for message #{}: {}", msgNum, e.getMessage());
        }
    }

    /**
     * Checks if the sender or subject matches VIP criteria or urgent keywords.
     *
     * @param sender  the email sender address/name
     * @param subject the email subject line
     * @return {@code true} if marked VIP or urgent; {@code false} otherwise
     */
    private boolean isVipSenderOrSubject(String sender, String subject) {
        if (sender == null) sender = "";
        if (subject == null) subject = "";
        String combined = (sender + " " + subject).toLowerCase();
        return combined.contains("urgent") || combined.contains("emergency") || combined.contains("critical")
                || combined.contains("vip") || combined.contains("action required");
    }

    /**
     * Reads lines from the socket reader until the matching command completion tag is found.
     *
     * @param tag the expected command tag
     * @return the complete response string
     * @throws Exception if an I/O error occurs
     */
    private String readUntilTag(String tag) throws Exception {
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = socketReader.readLine()) != null) {
            sb.append(line).append("\n");
            if (line.startsWith(tag + " ")) {
                break;
            }
        }
        return sb.toString();
    }

    /**
     * Quotes and escapes a credential or argument string as an IMAP quoted-string literal.
     *
     * @param input raw string value (may be {@code null})
     * @return double-quoted string with backslashes and quotes escaped, or {@code ""} if {@code null}
     */
    private String quoteString(String input) {
        if (input == null) return "\"\"";
        // Escape backslashes before double quotes per RFC 3501 quoted-string rules
        return "\"" + input.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /**
     * Resolves the Gmail IMAP username from Spring configuration or environment variables.
     *
     * @return configured username, or {@code null} if {@link #environment} is unavailable or unset
     */
    private String getUsername() {
        if (pluginContext == null) return null;
        String user = getProp("gmail.username", "");
        // Fall back to uppercase environment-style key when Spring property is absent
        if (user == null || user.isBlank()) {
            user = getProp("GMAIL_USER", "");
        }
        return user;
    }

    /**
     * Resolves the Gmail IMAP password or app password from Spring configuration or environment variables.
     *
     * @return configured password, or {@code null} if {@link #environment} is unavailable or unset
     */
    private String getPassword() {
        if (pluginContext == null) return null;
        String pass = getProp("gmail.password", "");
        // Fall back to GMAIL_APP_PASSWORD when gmail.password is not set
        if (pass == null || pass.isBlank()) {
            pass = getProp("GMAIL_APP_PASSWORD", "");
        }
        return pass;
    }

    /**
     * Best-effort cleanup that sends IMAP {@code LOGOUT}, closes the TLS socket, and clears I/O references.
     */
    private void closeSocket() {
        try {
            if (socketWriter != null) {
                socketWriter.println("LOGOUT");
                socketWriter.flush();
            }
        } catch (Exception ignored) {}
        try {
            if (activeSocket != null && !activeSocket.isClosed()) {
                activeSocket.close();
            }
        } catch (Exception ignored) {}
        // Clear references so subsequent reconnects create fresh streams
        activeSocket = null;
        socketWriter = null;
        socketReader = null;
    }
}
