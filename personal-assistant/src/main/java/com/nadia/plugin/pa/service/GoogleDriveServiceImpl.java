package com.nadia.plugin.pa.service;

import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.pa.PluginProcessUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.stage.Window;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service providing seamless integration with Google Drive and Google Docs via the {@code gws} CLI.
 * <p>
 * Converts CommonMark / GFM formatted Markdown into styled HTML documents and uploads them to Google Drive
 * as native Google Docs ({@code application/vnd.google-apps.document}), preserving headings, tables,
 * lists, bold, italics, blockquotes, and code snippets. Automatically launches the newly created document
 * in the user's default web browser upon completion.
 * </p>
 *
 * <p><b>Execution &amp; Thread Safety:</b></p>
 * Process execution is dispatched asynchronously on background threads to ensure the JavaFX Application
 * Thread remains completely responsive. Feedback and alert dialogs are dispatched safely via {@link Platform#runLater}.
 */
public class GoogleDriveServiceImpl implements GoogleDriveService {
    private final NadiaPluginContext pluginContext;
    public GoogleDriveServiceImpl() { this(null); }
    public GoogleDriveServiceImpl(NadiaPluginContext pluginContext) { this.pluginContext = pluginContext; }

    /** SLF4J logger for {@code gws} CLI invocation, upload status, and browser launch diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(GoogleDriveService.class);

    /** Shared Jackson mapper used to parse JSON responses and error payloads from the {@code gws} CLI. */
    private static final ObjectMapper objectMapper = new ObjectMapper();

    /** Regex matching the first Markdown level-1 heading ({@code # Title}) for fallback title derivation. */
    private static final Pattern H1_TITLE_PATTERN = Pattern.compile("^#\\s+(.+)$", Pattern.MULTILINE);

    /**
     * Resolves the absolute path or command name of the Google Workspace CLI ({@code gws}).
     *
     * @return absolute path to {@code gws.exe} / {@code gws}, or {@code "gws"} if found on system PATH
     */
    public static String resolveGwsBinary() {
        // Probe user home ~/.gws first (Windows then Unix), then %LOCALAPPDATA%, before falling back to PATH
        String userHome = System.getProperty("user.home");
        if (userHome != null) {
            File dotGws = new File(userHome, ".gws\\gws.exe");
            if (dotGws.exists()) return dotGws.getAbsolutePath();
            File dotGwsUnix = new File(userHome, ".gws/gws");
            if (dotGwsUnix.exists()) return dotGwsUnix.getAbsolutePath();
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null) {
            File appGws = new File(localAppData, "gws\\gws.exe");
            if (appGws.exists()) return appGws.getAbsolutePath();
        }
        return "gws";
    }

    /**
     * Checks whether the {@code gws} CLI binary is installed and executable.
     *
     * @return {@code true} if {@code gws} is accessible, {@code false} otherwise
     */
    public static boolean isGwsAvailable() {
        try {
            String gwsBin = resolveGwsBinary();
            ProcessBuilder pb = new ProcessBuilder(gwsBin, "--version");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            // Bound version probe so a hung CLI binary never stalls UI availability checks
            boolean finished = p.waitFor(3, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (Exception e) {
            logger.debug("[GoogleDriveService] gws binary check failed: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Converts raw Markdown text into a fully styled standalone HTML document optimized for
     * Google Docs import (including table borders, header shading, typography, and padding).
     *
     * @param documentTitle title of the document
     * @param markdownText CommonMark/GFM markdown content
     * @return standalone HTML document string
     */
    public static String markdownToStyledHtml(String documentTitle, String markdownText) {
        String safeTitle = (documentTitle != null && !documentTitle.isBlank()) ? documentTitle : "Nadia Document";
        String content = (markdownText != null) ? markdownText : "";

        // Transform task checklists into visual checkbox glyphs
        content = content.replaceAll("(?m)^(\\s*[-*+]\\s+)\\[x\\]\\s+", "$1☑ ")
                .replaceAll("(?m)^(\\s*[-*+]\\s+)\\[ \\]\\s+", "$1☐ ");

        List<Extension> extensions = List.of(
                TablesExtension.create(),
                StrikethroughExtension.create()
        );

        Parser parser = Parser.builder().extensions(extensions).build();
        Node document = parser.parse(content);
        HtmlRenderer renderer = HtmlRenderer.builder().extensions(extensions).build();
        String bodyHtml = renderer.render(document);

        return "<!DOCTYPE html>\n" +
                "<html>\n" +
                "<head>\n" +
                "  <meta charset=\"utf-8\">\n" +
                "  <title>" + escapeHtml(safeTitle) + "</title>\n" +
                "  <style>\n" +
                "    body {\n" +
                "      font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;\n" +
                "      color: #1e293b;\n" +
                "      line-height: 1.6;\n" +
                "      font-size: 11pt;\n" +
                "      margin: 40px;\n" +
                "    }\n" +
                "    h1, h2, h3, h4, h5, h6 {\n" +
                "      color: #0f172a;\n" +
                "      font-weight: bold;\n" +
                "      margin-top: 1.3em;\n" +
                "      margin-bottom: 0.5em;\n" +
                "    }\n" +
                "    h1 { font-size: 22pt; border-bottom: 1px solid #e2e8f0; padding-bottom: 6px; }\n" +
                "    h2 { font-size: 16pt; border-bottom: 1px solid #e2e8f0; padding-bottom: 4px; }\n" +
                "    h3 { font-size: 13pt; }\n" +
                "    p { margin: 0.8em 0; }\n" +
                "    table {\n" +
                "      border-collapse: collapse;\n" +
                "      width: 100%;\n" +
                "      margin: 16px 0;\n" +
                "      font-size: 10pt;\n" +
                "    }\n" +
                "    th, td {\n" +
                "      border: 1px solid #cbd5e1;\n" +
                "      padding: 6px 10px;\n" +
                "      text-align: left;\n" +
                "      vertical-align: top;\n" +
                "    }\n" +
                "    th {\n" +
                "      background-color: #f1f5f9;\n" +
                "      font-weight: bold;\n" +
                "      color: #0f172a;\n" +
                "    }\n" +
                "    tr:nth-child(even) td {\n" +
                "      background-color: #f8fafc;\n" +
                "    }\n" +
                "    blockquote {\n" +
                "      border-left: 4px solid #6366f1;\n" +
                "      background-color: #f5f3ff;\n" +
                "      color: #334155;\n" +
                "      margin: 16px 0;\n" +
                "      padding: 8px 16px;\n" +
                "    }\n" +
                "    code {\n" +
                "      font-family: Consolas, 'Courier New', Courier, monospace;\n" +
                "      background-color: #f1f5f9;\n" +
                "      color: #0f172a;\n" +
                "      padding: 2px 5px;\n" +
                "      border-radius: 3px;\n" +
                "      font-size: 9.5pt;\n" +
                "    }\n" +
                "    pre {\n" +
                "      background-color: #f8fafc;\n" +
                "      border: 1px solid #e2e8f0;\n" +
                "      padding: 12px 14px;\n" +
                "      border-radius: 6px;\n" +
                "      overflow-x: auto;\n" +
                "    }\n" +
                "    pre code {\n" +
                "      background-color: transparent;\n" +
                "      padding: 0;\n" +
                "    }\n" +
                "    ul, ol {\n" +
                "      margin: 10px 0;\n" +
                "      padding-left: 28px;\n" +
                "    }\n" +
                "    li { margin-bottom: 4px; }\n" +
                "    a {\n" +
                "      color: #2563eb;\n" +
                "      text-decoration: underline;\n" +
                "    }\n" +
                "    hr {\n" +
                "      border: 0;\n" +
                "      border-top: 1px solid #e2e8f0;\n" +
                "      margin: 24px 0;\n" +
                "    }\n" +
                "  </style>\n" +
                "</head>\n" +
                "<body>\n" +
                bodyHtml +
                "</body>\n" +
                "</html>\n";
    }

    /**
     * Derives a clean user-facing document title from a filename or markdown content.
     *
     * @param rawTitle initial title or filename
     * @param markdown markdown content
     * @return clean title
     */
    public static String cleanDocumentTitle(String rawTitle, String markdown) {
        if (rawTitle != null && !rawTitle.isBlank()) {
            String t = rawTitle.trim();
            if (t.toLowerCase().endsWith(".md")) {
                t = t.substring(0, t.length() - 3);
            }
            if (t.toLowerCase().endsWith(".markdown")) {
                t = t.substring(0, t.length() - 9);
            }
            t = t.replace('_', ' ').replace('-', ' ').trim();
            // Treat generic placeholder names as unset so we fall through to the first H1 heading
            if (!t.isEmpty() && !t.equalsIgnoreCase("untitled") && !t.equalsIgnoreCase("untitled document")) {
                return t;
            }
        }

        if (markdown != null) {
            Matcher m = H1_TITLE_PATTERN.matcher(markdown);
            if (m.find()) {
                String h1 = m.group(1).trim();
                if (!h1.isEmpty()) {
                    return h1;
                }
            }
        }

        return "Nadia Document";
    }

    /**
     * Derives a clean filename for raw Markdown file uploads on Google Drive.
     *
     * @param rawTitle initial title or filename
     * @param markdown markdown content
     * @return filename ending in {@code .md}
     */
    public static String cleanMarkdownFilename(String rawTitle, String markdown) {
        if (rawTitle != null && !rawTitle.isBlank()) {
            String t = rawTitle.trim();
            if (t.toLowerCase().endsWith(".md") && !t.equalsIgnoreCase("untitled.md")) {
                return t;
            }
            if (t.toLowerCase().endsWith(".markdown") && !t.equalsIgnoreCase("untitled.markdown")) {
                return t.substring(0, t.length() - 9) + ".md";
            }
            if (!t.equalsIgnoreCase("untitled") && !t.equalsIgnoreCase("untitled document")) {
                return t + ".md";
            }
        }
        String base = cleanDocumentTitle(rawTitle, markdown);
        if (base.toLowerCase().endsWith(".md")) {
            return base;
        }
        return base + ".md";
    }

    /**
     * Exports formatted Markdown to a new Google Doc in Google Drive and opens it in the default browser.
     *
     * @param documentTitle document title
     * @param markdownText markdown content
     * @param ownerWindow parent window for alerts
     * @return CompletableFuture completing with the Google Doc URL upon success
     */
    public static CompletableFuture<String> exportMarkdownToGoogleDoc(
            String documentTitle,
            String markdownText,
            Window ownerWindow
    ) {
        return CompletableFuture.supplyAsync(() -> {
            String gwsBin = resolveGwsBinary();
            String cleanTitle = cleanDocumentTitle(documentTitle, markdownText);
            String styledHtml = markdownToStyledHtml(cleanTitle, markdownText);

            File tempHtml = null;
            try {
                tempHtml = File.createTempFile("nadia_gdoc_", ".html");
                Files.writeString(tempHtml.toPath(), styledHtml, StandardCharsets.UTF_8);

                File parentDir = tempHtml.getParentFile();
                String jsonBody = "{\"name\":\"" + escapeJson(cleanTitle) + "\",\"mimeType\":\"application/vnd.google-apps.document\"}";

                List<String> cmd = new ArrayList<>();
                cmd.add(gwsBin);
                cmd.add("drive");
                cmd.add("files");
                cmd.add("create");
                cmd.add("--upload");
                // Pass only the filename and set pb.directory(parentDir) to avoid Windows/gws path-quoting issues
                cmd.add(tempHtml.getName());
                cmd.add("--upload-content-type");
                cmd.add("text/html");
                cmd.add("--json");

                // Windows CreateProcess strips unescaped quotes in arguments unless backslash-escaped
                boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
                if (isWindows) {
                    cmd.add(jsonBody.replace("\"", "\\\""));
                } else {
                    cmd.add(jsonBody);
                }

                logger.info("[GoogleDriveService] Uploading document '{}' to Google Drive via gws...", cleanTitle);
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(parentDir);
                pb.redirectErrorStream(true);
                Process process = pb.start();

                PluginProcessUtils.ProcessResult procResult =
                        PluginProcessUtils.awaitProcessOutput(
                                process, 25, TimeUnit.SECONDS, true, StandardCharsets.UTF_8);
                if (!procResult.finished()) {
                    throw new RuntimeException("Google Drive upload timed out after 25 seconds.");
                }

                int exitCode = procResult.exitCode();
                String rawOutput = procResult.output().trim();
                logger.debug("[GoogleDriveService] gws create output (exit code {}): {}", exitCode, rawOutput);

                if (exitCode != 0) {
                    String errorMsg = extractErrorMessage(rawOutput);
                    throw new RuntimeException(errorMsg);
                }

                // Slice the JSON object bounds to tolerate any non-JSON diagnostic lines emitted around stdout
                int jsonStart = rawOutput.indexOf('{');
                int jsonEnd = rawOutput.lastIndexOf('}');
                if (jsonStart < 0 || jsonEnd <= jsonStart) {
                    throw new RuntimeException("Invalid response received from Google Workspace CLI: " + rawOutput);
                }

                JsonNode root = objectMapper.readTree(rawOutput.substring(jsonStart, jsonEnd + 1));
                String docId = root.path("id").asText(null);
                if (docId == null || docId.isBlank()) {
                    throw new RuntimeException("Google Drive response did not contain a valid document ID.");
                }

                String docUrl = "https://docs.google.com/document/d/" + docId + "/edit";
                logger.info("[GoogleDriveService] Successfully created Google Doc '{}': {}", cleanTitle, docUrl);

                // Open newly created document in default browser
                boolean opened = openInBrowser(docUrl);
                if (!opened) {
                    logger.warn("[GoogleDriveService] Could not automatically open browser for URL: {}", docUrl);
                }

                return docUrl;
            } catch (Exception ex) {
                logger.error("[GoogleDriveService] Failed to export document to Google Drive: {}", ex.getMessage(), ex);
                Platform.runLater(() -> showErrorAlert(ex.getMessage(), ownerWindow));
                throw new RuntimeException(ex);
            } finally {
                if (tempHtml != null && tempHtml.exists()) {
                    try {
                        tempHtml.delete();
                    } catch (Exception ignored) {
                    }
                }
            }
        });
    }

    /**
     * Exports raw Markdown content as a {@code .md} file on Google Drive and opens it in the default browser.
     *
     * @param documentTitle document title or filename
     * @param markdownText markdown content
     * @param ownerWindow parent window for alerts
     * @return CompletableFuture completing with the Google Drive view URL upon success
     */
    public static CompletableFuture<String> exportMarkdownFileToGoogleDrive(
            String documentTitle,
            String markdownText,
            Window ownerWindow
    ) {
        return CompletableFuture.supplyAsync(() -> {
            String gwsBin = resolveGwsBinary();
            String cleanFilename = cleanMarkdownFilename(documentTitle, markdownText);
            String content = (markdownText != null) ? markdownText : "";

            File tempMd = null;
            try {
                tempMd = File.createTempFile("nadia_upload_", ".md");
                Files.writeString(tempMd.toPath(), content, StandardCharsets.UTF_8);

                File parentDir = tempMd.getParentFile();
                String jsonBody = "{\"name\":\"" + escapeJson(cleanFilename) + "\"}";

                List<String> cmd = new ArrayList<>();
                cmd.add(gwsBin);
                cmd.add("drive");
                cmd.add("files");
                cmd.add("create");
                cmd.add("--upload");
                // Pass relative filename alongside pb.directory(parentDir) for reliable CLI resolution
                cmd.add(tempMd.getName());
                cmd.add("--upload-content-type");
                cmd.add("text/markdown");
                cmd.add("--json");

                // Escape inner quotes on Windows so CreateProcess preserves the JSON payload intact
                boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
                if (isWindows) {
                    cmd.add(jsonBody.replace("\"", "\\\""));
                } else {
                    cmd.add(jsonBody);
                }

                logger.info("[GoogleDriveService] Uploading Markdown file '{}' to Google Drive via gws...", cleanFilename);
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(parentDir);
                pb.redirectErrorStream(true);
                Process process = pb.start();

                PluginProcessUtils.ProcessResult procResult =
                        PluginProcessUtils.awaitProcessOutput(
                                process, 25, TimeUnit.SECONDS, true, StandardCharsets.UTF_8);
                if (!procResult.finished()) {
                    throw new RuntimeException("Google Drive upload timed out after 25 seconds.");
                }

                int exitCode = procResult.exitCode();
                String rawOutput = procResult.output().trim();
                logger.debug("[GoogleDriveService] gws create output (exit code {}): {}", exitCode, rawOutput);

                if (exitCode != 0) {
                    String errorMsg = extractErrorMessage(rawOutput);
                    throw new RuntimeException(errorMsg);
                }

                // Isolate the JSON response object in case CLI output includes extra status lines
                int jsonStart = rawOutput.indexOf('{');
                int jsonEnd = rawOutput.lastIndexOf('}');
                if (jsonStart < 0 || jsonEnd <= jsonStart) {
                    throw new RuntimeException("Invalid response received from Google Workspace CLI: " + rawOutput);
                }

                JsonNode root = objectMapper.readTree(rawOutput.substring(jsonStart, jsonEnd + 1));
                String fileId = root.path("id").asText(null);
                if (fileId == null || fileId.isBlank()) {
                    throw new RuntimeException("Google Drive response did not contain a valid file ID.");
                }

                String driveUrl = "https://drive.google.com/file/d/" + fileId + "/view";
                logger.info("[GoogleDriveService] Successfully uploaded Markdown file '{}': {}", cleanFilename, driveUrl);

                boolean opened = openInBrowser(driveUrl);
                if (!opened) {
                    logger.warn("[GoogleDriveService] Could not automatically open browser for URL: {}", driveUrl);
                }

                return driveUrl;
            } catch (Exception ex) {
                logger.error("[GoogleDriveService] Failed to upload Markdown file to Google Drive: {}", ex.getMessage(), ex);
                Platform.runLater(() -> showErrorAlert(ex.getMessage(), ownerWindow));
                throw new RuntimeException(ex);
            } finally {
                if (tempMd != null && tempMd.exists()) {
                    try {
                        tempMd.delete();
                    } catch (Exception ignored) {
                    }
                }
            }
        });
    }

    /**
     * Unified export method supporting both Google Doc and raw Markdown formats.
     *
     * @param documentTitle title or filename
     * @param markdownText markdown content
     * @param format target format (Google Doc or raw Markdown)
     * @param ownerWindow parent window for alerts
     * @return CompletableFuture completing with the URL of the created item
     */
    public static CompletableFuture<String> exportToGoogleDrive(
            String documentTitle,
            String markdownText,
            GoogleDriveFormat format,
            Window ownerWindow
    ) {
        if (format == GoogleDriveFormat.MARKDOWN) {
            return exportMarkdownFileToGoogleDrive(documentTitle, markdownText, ownerWindow);
        } else {
            return exportMarkdownToGoogleDoc(documentTitle, markdownText, ownerWindow);
        }
    }

    /**
     * Opens a web URL in the system's default browser.
     *
     * @param url target URL
     * @return {@code true} if the browser was successfully invoked
     */
    public static boolean openInBrowser(String url) {
        if (url == null || url.isBlank()) return false;
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                return true;
            }
        } catch (Exception e) {
            logger.debug("[GoogleDriveService] Desktop.browse failed, trying OS fallback: {}", e.getMessage());
        }

        // Fall back to OS-specific shell openers when AWT Desktop browsing is unsupported or fails
        try {
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("win")) {
                new ProcessBuilder("cmd", "/c", "start", "", url).start();
                return true;
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
                return true;
            } else if (os.contains("linux")) {
                new ProcessBuilder("xdg-open", url).start();
                return true;
            }
        } catch (Exception ex) {
            logger.error("[GoogleDriveService] OS fallback failed to open browser for URL: {}", url, ex);
        }
        return false;
    }

    /**
     * Parses a human-readable error message from failed {@code gws} CLI output.
     * Prefers structured JSON {@code error.message} fields and falls back to authentication hints.
     *
     * @param rawOutput combined stdout/stderr output returned by the {@code gws} process
     * @return extracted error message suitable for logging and user alerts
     */
    private static String extractErrorMessage(String rawOutput) {
        try {
            int start = rawOutput.indexOf('{');
            int end = rawOutput.lastIndexOf('}');
            if (start >= 0 && end > start) {
                JsonNode errNode = objectMapper.readTree(rawOutput.substring(start, end + 1));
                if (errNode.has("error")) {
                    JsonNode error = errNode.get("error");
                    String msg = error.path("message").asText("");
                    if (!msg.isBlank()) {
                        return msg;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        // Surface actionable login instructions when CLI output indicates missing/expired credentials
        if (rawOutput.contains("Auth error") || rawOutput.contains("unauthenticated") || rawOutput.contains("credentials")) {
            return "Google Workspace authentication required. Run 'gws auth login' in your terminal.";
        }
        return "Failed to upload to Google Drive: " + rawOutput;
    }

    /**
     * Displays a modal JavaFX error alert describing a Google Drive export failure.
     * Must be invoked on the JavaFX Application Thread.
     *
     * @param errorMessage detailed error message (may be {@code null} or blank)
     * @param ownerWindow  optional owner window for modal positioning
     */
    private static void showErrorAlert(String errorMessage, Window ownerWindow) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.google_drive_export_error", "Google Drive Export Error"));
        alert.setHeaderText(com.nadia.app.plugin.api.PluginI18n.t("plugin.pa.ui.could_not_save_to_google_drive", "Could Not Save to Google Drive"));

        String displayMsg = (errorMessage != null && !errorMessage.isBlank())
                ? errorMessage
                : "An unexpected error occurred while uploading to Google Drive.";

        if (displayMsg.contains("gws auth login") || displayMsg.contains("unauthenticated") || displayMsg.contains("credentials")) {
            displayMsg += "\n\nPlease authenticate Google Workspace CLI by running:\n  gws auth login";
        }

        alert.setContentText(displayMsg);
        if (ownerWindow != null && ownerWindow.isShowing()) {
            alert.initOwner(ownerWindow);
        }
        alert.showAndWait();
    }

    /**
     * Escapes special HTML characters in plain text for safe embedding inside HTML elements.
     *
     * @param text raw text (may be {@code null})
     * @return HTML-escaped string, or {@code ""} if {@code text} is {@code null}
     */
    private static String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    /**
     * Escapes special control characters and quotes for safe interpolation into a JSON string literal.
     *
     * @param text raw text (may be {@code null})
     * @return JSON-escaped string, or {@code ""} if {@code text} is {@code null}
     */
    private static String escapeJson(String text) {
        if (text == null) return "";
        return text.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\b", "\\b")
                .replace("\f", "\\f")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
