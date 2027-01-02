package com.nadia.plugin.music.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.print.PrinterJob;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

/**
 * Prints ABC sheet music (full score, a single selected instrument part, or all instrument parts
 * separated onto individual pages) as crisp vector SVG musical staves via JavaFX {@link PrinterJob}
 * and an offscreen {@link WebView} running Nadia's bundled {@code /abcjs-basic-min.js}.
 *
 * <p><b>Threading:</b> Must be invoked on the JavaFX Application Thread.</p>
 */
public final class MusicSheetPrinter {

    /** SLF4J logger for sheet music printing diagnostics. */
    private static final Logger logger = LoggerFactory.getLogger(MusicSheetPrinter.class);

    /** Shared Jackson mapper for JSON-escaping ABC strings into printable HTML. */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** Cached bundled {@code /abcjs-basic-min.js} script loaded from host Nadia classpath. */
    private static volatile String cachedAbcjsScript;

    /**
     * Private utility constructor.
     */
    private MusicSheetPrinter() {
        // Utility class
    }

    /**
     * Prints one or more {@link AbcInstrumentPartExtractor.InstrumentPart} sections using the system
     * print dialog, inserting a clean page break between each instrument part when printing multiple parts.
     *
     * @param parts    ordered list of parts to print (1 part for full score or single instrument; N parts for all instruments)
     * @param owner    owner JavaFX window for the native print dialog (may be {@code null})
     * @param onStatus callback receiving human-readable print completion or error status
     */
    public static void printParts(
            List<AbcInstrumentPartExtractor.InstrumentPart> parts,
            Window owner,
            Consumer<String> onStatus) {
        if (parts == null || parts.isEmpty()) {
            if (onStatus != null) {
                onStatus.accept("No sheet music available to print.");
            }
            return;
        }

        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            if (onStatus != null) {
                onStatus.accept("No system printer available.");
            }
            return;
        }
        if (!job.showPrintDialog(owner)) {
            if (onStatus != null) {
                onStatus.accept("Print canceled.");
            }
            return;
        }

        try {
            WebView printWebView = new WebView();
            printWebView.setPrefSize(780, 1020);
            WebEngine engine = printWebView.getEngine();

            engine.getLoadWorker().stateProperty().addListener((_, _, newState) -> {
                if (newState == Worker.State.SUCCEEDED) {
                    // Wait briefly off-thread so abcjs finishes laying out SVG staves, then print via
                    // Platform.runLater (NOT inside PauseTransition/Animation, which triggers
                    // "Printing is not allowed during animation or layout processing").
                    Thread.ofVirtual().name("music-sheet-printer-delay").start(() -> {
                        try {
                            Thread.sleep(350);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                        }
                        Platform.runLater(() -> {
                            try {
                                engine.print(job);
                                boolean ok = job.endJob();
                                if (onStatus != null) {
                                    onStatus.accept(ok
                                            ? "Sent " + parts.size() + " sheet music part(s) to printer."
                                            : "Print job did not complete.");
                                }
                            } catch (Exception e) {
                                logger.error("[MusicSheetPrinter] Error printing sheet music: {}", e.getMessage(), e);
                                try {
                                    job.cancelJob();
                                } catch (Exception ignored) {
                                    // Ignore cancel error
                                }
                                if (onStatus != null) {
                                    onStatus.accept("Print failed: " + e.getMessage());
                                }
                            }
                        });
                    });
                } else if (newState == Worker.State.FAILED) {
                    job.cancelJob();
                    if (onStatus != null) {
                        onStatus.accept("Failed to render printable sheet music.");
                    }
                }
            });

            engine.loadContent(buildPrintableHtml(parts), "text/html");
        } catch (Throwable t) {
            logger.error("[MusicSheetPrinter] Print setup failed: {}", t.getMessage(), t);
            job.cancelJob();
            if (onStatus != null) {
                Platform.runLater(() -> onStatus.accept("Print error: " + t.getMessage()));
            }
        }
    }

    /**
     * Builds a print-ready HTML document rendering each {@link AbcInstrumentPartExtractor.InstrumentPart}
     * with clean page breaks between instruments and high-contrast black-on-white SVG staves.
     *
     * @param parts list of parts to include in the printout
     * @return complete HTML document string
     */
    public static String buildPrintableHtml(List<AbcInstrumentPartExtractor.InstrumentPart> parts) {
        String inlineAbcjs = loadAbcjsScript();
        StringBuilder html = new StringBuilder(inlineAbcjs != null ? inlineAbcjs.length() + 4096 : 4096);
        html.append("""
                <!DOCTYPE html>
                <html>
                <head>
                  <meta charset="UTF-8" />
                  <style>
                    @page { margin: 14mm; }
                    html, body {
                      margin: 0;
                      padding: 0;
                      background: #ffffff;
                      color: #000000;
                      font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, serif;
                    }
                    .part-section {
                      padding: 8px 4px;
                    }
                    .part-break {
                      page-break-after: always;
                      break-after: page;
                    }
                    .part-banner {
                      font-size: 13px;
                      font-weight: bold;
                      color: #334155;
                      border-bottom: 1px solid #cbd5e1;
                      padding-bottom: 4px;
                      margin-bottom: 8px;
                    }
                    svg {
                      display: block;
                      max-width: 100%;
                      height: auto;
                    }
                  </style>
                """);
        if (inlineAbcjs != null && !inlineAbcjs.isBlank()) {
            html.append("<script>\n").append(inlineAbcjs).append("\n</script>\n");
        }
        html.append("</head>\n<body>\n");

        for (int i = 0; i < parts.size(); i++) {
            AbcInstrumentPartExtractor.InstrumentPart part = parts.get(i);
            String cls = (i < parts.size() - 1) ? "part-section part-break" : "part-section";
            html.append("<div class=\"").append(cls).append("\">\n");
            html.append("  <div class=\"part-banner\">").append(escapeHtml(part.displayLabel())).append("</div>\n");
            html.append("  <div id=\"part-").append(i).append("\"></div>\n");
            html.append("</div>\n");
        }

        html.append("<script>\n");
        html.append("var scores = [");
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) html.append(',');
            try {
                html.append(OBJECT_MAPPER.writeValueAsString(parts.get(i).abcScore()));
            } catch (Exception e) {
                html.append("\"\"");
            }
        }
        html.append("];\n");
        html.append("""
                var lib = window.ABCJS || window.abcjs;
                if (lib && lib.renderAbc) {
                  for (var i = 0; i < scores.length; i++) {
                    lib.renderAbc('part-' + i, scores[i], {
                      responsive: 'resize',
                      oneSvgPerLine: true,
                      staffwidth: 700,
                      paddingtop: 4,
                      paddingbottom: 8
                    });
                  }
                }
                </script>
                </body>
                </html>
                """);
        return html.toString();
    }

    /** Loads and caches {@code /abcjs-basic-min.js} from the host Nadia classpath. */
    private static String loadAbcjsScript() {
        String existing = cachedAbcjsScript;
        if (existing != null) {
            return existing;
        }
        ClassLoader[] loaders = {
                Thread.currentThread().getContextClassLoader(),
                MusicSheetPrinter.class.getClassLoader(),
                ClassLoader.getSystemClassLoader()
        };
        for (ClassLoader cl : loaders) {
            if (cl == null) continue;
            try (InputStream in = cl.getResourceAsStream("abcjs-basic-min.js")) {
                if (in != null) {
                    String loaded = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    cachedAbcjsScript = loaded;
                    return loaded;
                }
            } catch (Exception ignored) {
                // Try next classloader
            }
        }
        return null;
    }

    /** Minimal HTML escaping for part banner labels. */
    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
