package com.nadia.plugin.pa.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableBody;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableHead;
import org.commonmark.ext.gfm.tables.TableRow;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.ListItem;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.Parser;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CommonMark + GFM JavaFX Markdown renderer used inside Personal Assistant dashboard cards
 * (such as Staff Briefs &amp; Updates) to render headings, bold/italic/strikethrough text,
 * inline code, fenced code blocks, bullet/ordered lists, blockquotes, GFM tables, horizontal
 * rules, and clickable web links.
 */
final class MarkdownCardRenderer {

    /** Shared CommonMark parser configured with GFM Tables and Strikethrough extensions. */
    private static final Parser PARSER = Parser.builder()
            .extensions(List.<Extension>of(
                    TablesExtension.create(),
                    StrikethroughExtension.create()))
            .build();

    /** Matches bare {@code http://}, {@code https://}, or {@code www.} URLs inside plain text runs. */
    private static final Pattern BARE_URL_PATTERN = Pattern.compile(
            "((?:https?://[a-zA-Z0-9_./#?=&%\\-:+~@!$*',;()]+)|(?:(?<![\\w/@])www\\.[a-zA-Z0-9\\-]+(?:\\.[a-zA-Z0-9\\-]+)+(?:/[a-zA-Z0-9_./#?=&%\\-:+~@!$*',;()]*)?))",
            Pattern.CASE_INSENSITIVE
    );

    /** Private constructor preventing instantiation of this static utility class. */
    private MarkdownCardRenderer() {
    }

    /**
     * Parses a CommonMark/GFM Markdown string and returns a responsive {@link VBox} containing
     * styled JavaFX nodes.
     *
     * @param markdown  raw Markdown text (may be {@code null} or blank)
     * @param urlOpener callback invoked when a user clicks a hyperlink (may be {@code null})
     * @return styled {@link VBox} representing the rendered Markdown document
     */
    static VBox render(String markdown, Consumer<String> urlOpener) {
        VBox root = new VBox(5);
        root.setFillWidth(true);
        root.setMaxWidth(Double.MAX_VALUE);
        if (markdown == null || markdown.isBlank()) {
            return root;
        }

        org.commonmark.node.Node document = PARSER.parse(markdown.trim());
        renderBlocks(document, root.getChildren(), urlOpener, 0);
        return root;
    }

    /**
     * Walks block-level children of {@code parent} and appends rendered JavaFX nodes to {@code out}.
     *
     * @param parent    CommonMark parent AST node
     * @param out       target list of JavaFX child nodes
     * @param urlOpener hyperlink activation callback
     * @param depth     current nesting depth for lists/blockquotes
     */
    private static void renderBlocks(org.commonmark.node.Node parent, List<Node> out, Consumer<String> urlOpener, int depth) {
        for (org.commonmark.node.Node child = parent.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof Heading heading) {
                TextFlow flow = createInlineFlow(heading, urlOpener, true, false, false, headingFontSize(heading.getLevel()));
                flow.setPadding(new Insets(heading.getLevel() <= 2 ? 4 : 2, 0, 1, 0));
                out.add(flow);
            } else if (child instanceof Paragraph paragraph) {
                TextFlow flow = createInlineFlow(paragraph, urlOpener, false, false, false, 12.0);
                out.add(flow);
            } else if (child instanceof BulletList bulletList) {
                out.add(renderList(bulletList, false, 1, urlOpener, depth));
            } else if (child instanceof OrderedList orderedList) {
                int start = orderedList.getMarkerStartNumber() != null ? orderedList.getMarkerStartNumber() : 1;
                out.add(renderList(orderedList, true, start, urlOpener, depth));
            } else if (child instanceof BlockQuote quote) {
                VBox quoteBox = new VBox(4);
                quoteBox.setFillWidth(true);
                quoteBox.setStyle("-fx-border-color: #6366f1; -fx-border-width: 0 0 0 3px; -fx-padding: 3px 0 3px 8px; -fx-background-color: rgba(99, 102, 241, 0.08); -fx-background-radius: 0 4px 4px 0;");
                renderBlocks(quote, quoteBox.getChildren(), urlOpener, depth + 1);
                out.add(quoteBox);
            } else if (child instanceof FencedCodeBlock codeBlock) {
                out.add(createCodeBlock(codeBlock.getLiteral(), codeBlock.getInfo()));
            } else if (child instanceof IndentedCodeBlock codeBlock) {
                out.add(createCodeBlock(codeBlock.getLiteral(), null));
            } else if (child instanceof TableBlock tableBlock) {
                out.add(renderTable(tableBlock, urlOpener));
            } else if (child instanceof ThematicBreak) {
                Separator sep = new Separator();
                sep.setPadding(new Insets(3, 0, 3, 0));
                out.add(sep);
            } else {
                // Fallback for any other container block node
                renderBlocks(child, out, urlOpener, depth);
            }
        }
    }

    /**
     * Renders an unordered or ordered list as a vertically stacked {@link VBox} of marker + content rows.
     *
     * @param listNode  CommonMark list AST node
     * @param ordered   {@code true} for numbered lists, {@code false} for bullet lists
     * @param startNum  starting ordinal number for ordered lists
     * @param urlOpener hyperlink activation callback
     * @param depth     list nesting depth
     * @return styled {@link VBox} containing all list items
     */
    private static VBox renderList(org.commonmark.node.Node listNode, boolean ordered, int startNum, Consumer<String> urlOpener, int depth) {
        VBox listBox = new VBox(3);
        listBox.setFillWidth(true);
        if (depth > 0) {
            listBox.setPadding(new Insets(2, 0, 0, 14));
        }

        int idx = startNum;
        for (org.commonmark.node.Node item = listNode.getFirstChild(); item != null; item = item.getNext()) {
            if (!(item instanceof ListItem)) {
                continue;
            }
            HBox row = new HBox(6);
            row.setAlignment(Pos.TOP_LEFT);
            row.setFillHeight(false);

            String markerText = ordered ? (idx++ + ".") : (depth == 0 ? "•" : "◦");
            Label marker = new Label(markerText);
            marker.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: -accent-color, #818cf8;");
            marker.setMinWidth(ordered ? 18 : 10);

            VBox itemBody = new VBox(3);
            itemBody.setFillWidth(true);
            HBox.setHgrow(itemBody, Priority.ALWAYS);
            renderBlocks(item, itemBody.getChildren(), urlOpener, depth + 1);

            row.getChildren().addAll(marker, itemBody);
            listBox.getChildren().add(row);
        }
        return listBox;
    }

    /**
     * Renders a GFM {@link TableBlock} as a styled {@link GridPane}.
     *
     * @param tableBlock CommonMark table AST node
     * @param urlOpener  hyperlink activation callback
     * @return styled {@link GridPane}
     */
    private static GridPane renderTable(TableBlock tableBlock, Consumer<String> urlOpener) {
        GridPane grid = new GridPane();
        grid.setMaxWidth(Double.MAX_VALUE);
        grid.setStyle("-fx-border-color: -window-border; -fx-border-width: 1px; -fx-border-radius: 4px; -fx-background-radius: 4px;");

        List<List<String>> rowTexts = new ArrayList<>();
        int rowIdx = 0;
        int maxCols = 0;
        for (org.commonmark.node.Node section = tableBlock.getFirstChild(); section != null; section = section.getNext()) {
            boolean isHeader = section instanceof TableHead;
            if (!(isHeader || section instanceof TableBody)) {
                continue;
            }
            for (org.commonmark.node.Node rowNode = section.getFirstChild(); rowNode != null; rowNode = rowNode.getNext()) {
                if (!(rowNode instanceof TableRow)) {
                    continue;
                }
                List<String> currentRowTexts = new ArrayList<>();
                int colIdx = 0;
                for (org.commonmark.node.Node cellNode = rowNode.getFirstChild(); cellNode != null; cellNode = cellNode.getNext()) {
                    if (!(cellNode instanceof TableCell)) {
                        continue;
                    }
                    currentRowTexts.add(extractPlainText(cellNode));
                    TextFlow cellFlow = createInlineFlow(cellNode, urlOpener, isHeader, false, false, 11.5);
                    cellFlow.setMinWidth(0);
                    VBox cellBox = new VBox(cellFlow);
                    cellBox.setMinWidth(0);
                    cellBox.setMaxWidth(Double.MAX_VALUE);
                    cellBox.setFillWidth(true);
                    String bg = isHeader
                            ? "rgba(99, 102, 241, 0.18)"
                            : (rowIdx % 2 == 1 ? "rgba(255, 255, 255, 0.03)" : "transparent");
                    cellBox.setStyle("-fx-background-color: " + bg + "; -fx-padding: 4px 7px; -fx-border-color: rgba(148, 163, 184, 0.18); -fx-border-width: 0 1px 1px 0;");
                    grid.add(cellBox, colIdx, rowIdx);
                    colIdx++;
                }
                rowTexts.add(currentRowTexts);
                maxCols = Math.max(maxCols, colIdx);
                rowIdx++;
            }
        }
        double[] colPercents = computeTableColumnPercentages(rowTexts, maxCols);
        double minColPx = maxCols > 0 ? Math.min(40.0, 200.0 / maxCols) : 0.0;
        for (int c = 0; c < maxCols; c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(colPercents[c]);
            cc.setMinWidth(minColPx);
            cc.setHgrow(Priority.ALWAYS);
            cc.setFillWidth(true);
            grid.getColumnConstraints().add(cc);
        }
        return grid;
    }

    /**
     * Computes proportional column percentage widths (summing to 100%) with a minimum floor so
     * JavaFX {@link GridPane} never collapses narrower {@link TextFlow} columns to 1 character wide.
     *
     * @param rows    plain-text cell values per row
     * @param maxCols number of columns
     * @return percentage width array of length {@code maxCols}
     */
    static double[] computeTableColumnPercentages(List<List<String>> rows, int maxCols) {
        if (maxCols <= 0) {
            return new double[0];
        }
        if (maxCols == 1) {
            return new double[]{100.0};
        }
        double[] weights = new double[maxCols];
        for (int c = 0; c < maxCols; c++) {
            int headerLen = 0;
            int maxLen = 0;
            int longestWord = 0;
            long sumLen = 0;
            int nonEmpty = 0;
            for (int r = 0; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                String text = (c < row.size() && row.get(c) != null) ? row.get(c).trim() : "";
                int len = text.length();
                if (r == 0) {
                    headerLen = Math.min(len, 30);
                }
                if (len > 0) {
                    nonEmpty++;
                    sumLen += len;
                    maxLen = Math.max(maxLen, len);
                    for (String tok : text.split("\\s+")) {
                        longestWord = Math.max(longestWord, tok.length());
                    }
                }
            }
            double avgLen = nonEmpty > 0 ? (double) sumLen / nonEmpty : 0.0;
            double contentScore = Math.max(headerLen, avgLen * 0.65 + Math.min(maxLen, 120) * 0.35);
            double effectiveLen = Math.max(4.0, Math.max(Math.min(longestWord, 18), contentScore));
            weights[c] = Math.pow(effectiveLen, 0.7);
        }

        double minPct = Math.min(18.0, 50.0 / maxCols);
        double[] percents = new double[maxCols];
        boolean[] locked = new boolean[maxCols];
        while (true) {
            double lockedSum = 0.0;
            double unlockedWeightSum = 0.0;
            for (int c = 0; c < maxCols; c++) {
                if (locked[c]) {
                    lockedSum += percents[c];
                } else {
                    unlockedWeightSum += weights[c];
                }
            }
            double remainingPct = Math.max(0.0, 100.0 - lockedSum);
            boolean newlyLocked = false;
            for (int c = 0; c < maxCols; c++) {
                if (!locked[c]) {
                    double pct = unlockedWeightSum > 0.0
                            ? remainingPct * (weights[c] / unlockedWeightSum)
                            : remainingPct / maxCols;
                    if (pct < minPct) {
                        percents[c] = minPct;
                        locked[c] = true;
                        newlyLocked = true;
                    } else {
                        percents[c] = pct;
                    }
                }
            }
            if (!newlyLocked) {
                break;
            }
        }
        return percents;
    }

    /**
     * Creates a styled monospace code block card.
     *
     * @param literal raw code block text
     * @param info    optional language tag (may be {@code null} or blank)
     * @return styled {@link VBox}
     */
    private static VBox createCodeBlock(String literal, String info) {
        VBox box = new VBox(2);
        box.setFillWidth(true);
        box.setStyle("-fx-background-color: rgba(15, 23, 42, 0.72); -fx-background-radius: 5px; -fx-border-color: rgba(148, 163, 184, 0.2); -fx-border-radius: 5px; -fx-padding: 6px 8px;");
        if (info != null && !info.isBlank()) {
            Label lang = new Label(info.trim().toUpperCase());
            lang.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 9px; -fx-font-weight: bold; -fx-text-fill: #818cf8;");
            box.getChildren().add(lang);
        }
        String codeText = literal != null ? literal.stripTrailing() : "";
        Label codeLbl = new Label(codeText);
        codeLbl.setWrapText(true);
        codeLbl.setMaxWidth(Double.MAX_VALUE);
        codeLbl.setStyle("-fx-font-family: 'Consolas', 'Courier New', monospace; -fx-font-size: 11px; -fx-text-fill: #e2e8f0;");
        box.getChildren().add(codeLbl);
        return box;
    }

    /**
     * Builds a responsive {@link TextFlow} from all inline children of {@code parent}.
     *
     * @param parent    CommonMark node containing inline children
     * @param urlOpener hyperlink activation callback
     * @param bold      initial bold state
     * @param italic    initial italic state
     * @param strike    initial strikethrough state
     * @param fontSize  base font size in pixels
     * @return populated {@link TextFlow}
     */
    private static TextFlow createInlineFlow(
            org.commonmark.node.Node parent,
            Consumer<String> urlOpener,
            boolean bold,
            boolean italic,
            boolean strike,
            double fontSize) {
        TextFlow flow = new TextFlow();
        flow.setMaxWidth(Double.MAX_VALUE);
        List<Node> inlineNodes = new ArrayList<>();
        collectInlineNodes(parent, inlineNodes, urlOpener, bold, italic, strike, fontSize);
        flow.getChildren().addAll(inlineNodes);
        return flow;
    }

    /**
     * Recursively converts CommonMark inline AST nodes into styled JavaFX {@link Text} and {@link Hyperlink} nodes.
     *
     * @param parent    parent CommonMark node
     * @param out       target list of inline JavaFX nodes
     * @param urlOpener hyperlink activation callback
     * @param bold      whether bold formatting is active
     * @param italic    whether italic formatting is active
     * @param strike    whether strikethrough formatting is active
     * @param fontSize  font size in pixels
     */
    private static void collectInlineNodes(
            org.commonmark.node.Node parent,
            List<Node> out,
            Consumer<String> urlOpener,
            boolean bold,
            boolean italic,
            boolean strike,
            double fontSize) {
        for (org.commonmark.node.Node child = parent.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof org.commonmark.node.Text textNode) {
                appendTextWithBareUrls(textNode.getLiteral(), out, urlOpener, bold, italic, strike, fontSize);
            } else if (child instanceof StrongEmphasis) {
                collectInlineNodes(child, out, urlOpener, true, italic, strike, fontSize);
            } else if (child instanceof Emphasis) {
                collectInlineNodes(child, out, urlOpener, bold, true, strike, fontSize);
            } else if (child instanceof Strikethrough) {
                collectInlineNodes(child, out, urlOpener, bold, italic, true, fontSize);
            } else if (child instanceof Code codeNode) {
                Text t = new Text(codeNode.getLiteral());
                t.setStyle("-fx-font-family: 'Consolas', 'Courier New', monospace; -fx-font-weight: bold; -fx-font-size: " + Math.max(10.5, fontSize - 0.5) + "px; -fx-fill: #f43f5e;");
                out.add(t);
            } else if (child instanceof Link linkNode) {
                String label = extractPlainText(linkNode);
                String destination = linkNode.getDestination();
                if (label.isBlank()) {
                    label = destination != null ? destination : "";
                }
                out.add(createHyperlink(label, destination, urlOpener, fontSize));
            } else if (child instanceof SoftLineBreak || child instanceof HardLineBreak) {
                out.add(new Text("\n"));
            } else if (child instanceof HtmlInline htmlInline) {
                String raw = htmlInline.getLiteral();
                if (raw != null && raw.matches("(?i)<br\\s*/?>")) {
                    out.add(new Text("\n"));
                }
            } else {
                collectInlineNodes(child, out, urlOpener, bold, italic, strike, fontSize);
            }
        }
    }

    /**
     * Splits a plain text run on bare {@code http(s)://} or {@code www.} URLs so raw links inside
     * staff briefs become clickable {@link Hyperlink} controls.
     *
     * @param literal   raw text literal
     * @param out       target list of JavaFX inline nodes
     * @param urlOpener hyperlink activation callback
     * @param bold      bold flag
     * @param italic    italic flag
     * @param strike    strikethrough flag
     * @param fontSize  font size in pixels
     */
    private static void appendTextWithBareUrls(
            String literal,
            List<Node> out,
            Consumer<String> urlOpener,
            boolean bold,
            boolean italic,
            boolean strike,
            double fontSize) {
        if (literal == null || literal.isEmpty()) {
            return;
        }
        Matcher matcher = BARE_URL_PATTERN.matcher(literal);
        int lastEnd = 0;
        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                out.add(createStyledText(literal.substring(lastEnd, matcher.start()), bold, italic, strike, fontSize));
            }
            String rawUrl = matcher.group(1);
            String cleanUrl = trimTrailingPunctuation(rawUrl);
            String trailing = rawUrl.substring(cleanUrl.length());
            out.add(createHyperlink(cleanUrl, cleanUrl, urlOpener, fontSize));
            if (!trailing.isEmpty()) {
                out.add(createStyledText(trailing, bold, italic, strike, fontSize));
            }
            lastEnd = matcher.end();
        }
        if (lastEnd < literal.length()) {
            out.add(createStyledText(literal.substring(lastEnd), bold, italic, strike, fontSize));
        }
    }

    /**
     * Creates a styled JavaFX {@link Text} node honoring bold, italic, strikethrough, and font size.
     *
     * @param content  text content
     * @param bold     bold flag
     * @param italic   italic flag
     * @param strike   strikethrough flag
     * @param fontSize font size in pixels
     * @return styled {@link Text} node
     */
    private static Text createStyledText(String content, boolean bold, boolean italic, boolean strike, double fontSize) {
        Text t = new Text(content);
        StringBuilder style = new StringBuilder();
        style.append("-fx-font-size: ").append(fontSize).append("px; ");
        style.append("-fx-fill: ").append(bold ? "-title-color, #e2e8f0" : "-text-color, #e2e8f0").append("; ");
        if (bold) {
            style.append("-fx-font-weight: bold; ");
        }
        if (italic) {
            style.append("-fx-font-style: italic; ");
        }
        t.setStyle(style.toString());
        if (strike) {
            t.setStrikethrough(true);
        }
        return t;
    }

    /**
     * Creates a clickable JavaFX {@link Hyperlink} wired to {@code urlOpener}.
     *
     * @param label     visible link text
     * @param targetUrl destination URL
     * @param urlOpener browser opening callback
     * @param fontSize  font size in pixels
     * @return styled {@link Hyperlink}
     */
    private static Hyperlink createHyperlink(String label, String targetUrl, Consumer<String> urlOpener, double fontSize) {
        Hyperlink link = new Hyperlink(label);
        link.setCursor(Cursor.HAND);
        link.setStyle("-fx-text-fill: #818cf8; -fx-underline: true; -fx-padding: 0; -fx-border-color: transparent; -fx-background-color: transparent; -fx-font-size: " + fontSize + "px;");
        if (targetUrl != null && !targetUrl.isBlank()) {
            link.setTooltip(new Tooltip("🔗 " + targetUrl));
            if (urlOpener != null) {
                link.setOnAction(e -> urlOpener.accept(targetUrl));
            }
        }
        return link;
    }

    /**
     * Flattens all nested text children of a CommonMark node into a plain string.
     *
     * @param node root AST node
     * @return plain text content
     */
    private static String extractPlainText(org.commonmark.node.Node node) {
        StringBuilder sb = new StringBuilder();
        for (org.commonmark.node.Node c = node.getFirstChild(); c != null; c = c.getNext()) {
            if (c instanceof org.commonmark.node.Text t) {
                sb.append(t.getLiteral());
            } else if (c instanceof Code code) {
                sb.append(code.getLiteral());
            } else {
                sb.append(extractPlainText(c));
            }
        }
        return sb.toString();
    }

    /**
     * Strips trailing sentence punctuation from bare URLs while preserving balanced parentheses.
     *
     * @param rawUrl matched URL candidate
     * @return cleaned URL string
     */
    private static String trimTrailingPunctuation(String rawUrl) {
        String clean = rawUrl;
        while (!clean.isEmpty()) {
            char last = clean.charAt(clean.length() - 1);
            if (last == '.' || last == ',' || last == ';' || last == ':' || last == '!' || last == '?' || last == ']' || last == '\'') {
                clean = clean.substring(0, clean.length() - 1);
            } else if (last == ')') {
                long opens = clean.chars().filter(c -> c == '(').count();
                long closes = clean.chars().filter(c -> c == ')').count();
                if (closes > opens) {
                    clean = clean.substring(0, clean.length() - 1);
                } else {
                    break;
                }
            } else {
                break;
            }
        }
        return clean;
    }

    /**
     * Returns the pixel font size for a Markdown heading level (1–6).
     *
     * @param level heading level
     * @return font size in pixels
     */
    private static double headingFontSize(int level) {
        return switch (level) {
            case 1 -> 15.0;
            case 2 -> 14.0;
            case 3 -> 13.0;
            default -> 12.5;
        };
    }
}
