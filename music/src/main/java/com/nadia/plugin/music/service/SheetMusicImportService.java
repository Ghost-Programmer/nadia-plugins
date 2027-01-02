package com.nadia.plugin.music.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Loads sheet music inputs ({@code .pdf}, {@code .png}, {@code .jpg}, {@code .jpeg}) and prepares
 * normalized PNG page images ready for Vision LLM transcription and side-by-side visual proofreading.
 *
 * <p>PDF pages are rasterized via Apache PDFBox at {@value #DEFAULT_PDF_DPI} DPI (capped at
 * {@value #MAX_IMAGE_DIMENSION}px on the longest edge so staves stay razor-sharp while remaining
 * token-efficient for multimodal LLMs).</p>
 */
public final class SheetMusicImportService {

    /** Target rasterization DPI for sheet music PDF pages. */
    public static final float DEFAULT_PDF_DPI = 250f;

    /** Maximum pixel dimension (width or height) for prepared Vision LLM page images. */
    public static final int MAX_IMAGE_DIMENSION = 2200;

    /** Supported lowercase file extensions for sheet music import. */
    public static final Set<String> SUPPORTED_EXTENSIONS = Set.of(".pdf", ".png", ".jpg", ".jpeg");

    /**
     * Metadata and prepared page image files extracted from an imported PDF or image file.
     *
     * @param sourceFile       original user-selected {@code .pdf}, {@code .png}, or {@code .jpg} file
     * @param workingDir       temporary directory owning the prepared PNG page files
     * @param pageImages       ordered list of prepared PNG files (1-based page order)
     * @param totalSourcePages total page count in the source file ({@code 1} for standalone images)
     * @param titleHint        optional title hint from PDF metadata or file name
     * @param authorHint       optional composer/author hint from PDF metadata
     */
    public record PreparedSheetPages(
            Path sourceFile,
            Path workingDir,
            List<Path> pageImages,
            int totalSourcePages,
            String titleHint,
            String authorHint) implements AutoCloseable {

        /**
         * Deletes temporary rasterized files when no longer needed.
         */
        @Override
        public void close() {
            if (workingDir == null) {
                return;
            }
            for (Path img : pageImages) {
                try {
                    Files.deleteIfExists(img);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
            try {
                Files.deleteIfExists(workingDir);
            } catch (IOException ignored) {
                // Best-effort cleanup
            }
        }
    }

    /**
     * Returns whether the given file path has a supported sheet music image/PDF extension.
     *
     * @param path file path to inspect
     * @return {@code true} if {@code .pdf}, {@code .png}, {@code .jpg}, or {@code .jpeg}
     */
    public static boolean isSupportedFile(Path path) {
        if (path == null || path.getFileName() == null) {
            return false;
        }
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String ext : SUPPORTED_EXTENSIONS) {
            if (name.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Prepares one or more normalized PNG page images from a {@code .pdf}, {@code .png}, or {@code .jpg}/{@code .jpeg} file.
     *
     * @param sourceFile path to the sheet music file
     * @param pageRange  optional 1-based page range for PDFs (e.g., {@code "all"}, {@code "1-3"}, {@code "1,3,5"}); ignored for single images
     * @return {@link PreparedSheetPages} holding prepared PNG page files and metadata hints
     * @throws IOException if the file cannot be read, parsed, or rasterized
     */
    public PreparedSheetPages preparePages(Path sourceFile, String pageRange) throws IOException {
        if (sourceFile == null || !Files.isRegularFile(sourceFile)) {
            throw new IOException("Sheet music file not found: " + sourceFile);
        }
        if (!isSupportedFile(sourceFile)) {
            throw new IOException("Unsupported sheet music format. Please choose a .pdf, .png, .jpg, or .jpeg file.");
        }

        String fileName = sourceFile.getFileName().toString();
        String lower = fileName.toLowerCase(Locale.ROOT);
        String fallbackTitle = stripExtension(fileName).replace('_', ' ').replace('-', ' ').trim();
        Path workingDir = Files.createTempDirectory("nadia-music-import-");

        if (lower.endsWith(".pdf")) {
            return rasterizePdf(sourceFile, pageRange, workingDir, fallbackTitle);
        }
        return prepareSingleImage(sourceFile, workingDir, fallbackTitle);
    }

    /**
     * Parses a 1-based page range expression (e.g., {@code ""}, {@code "all"}, {@code "1-3"}, {@code "1, 3-5"})
     * into an ordered list of 0-based page indices bounded by {@code totalPages}.
     *
     * @param pageRange  page range specification
     * @param totalPages total pages available in the PDF
     * @return ordered, deduplicated list of 0-based page indices
     */
    public static List<Integer> parsePageRange(String pageRange, int totalPages) {
        if (totalPages <= 0) {
            return List.of();
        }
        if (pageRange == null || pageRange.isBlank() || "all".equalsIgnoreCase(pageRange.trim())) {
            List<Integer> all = new ArrayList<>(totalPages);
            for (int i = 0; i < totalPages; i++) {
                all.add(i);
            }
            return all;
        }
        Set<Integer> selected = new LinkedHashSet<>();
        for (String token : pageRange.split(",")) {
            String t = token.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (t.contains("-")) {
                String[] bounds = t.split("-", 2);
                int start = clampPage(parsePositiveInt(bounds[0].trim(), 1), totalPages);
                int end = clampPage(parsePositiveInt(bounds[1].trim(), totalPages), totalPages);
                if (start > end) {
                    int tmp = start;
                    start = end;
                    end = tmp;
                }
                for (int p = start; p <= end; p++) {
                    selected.add(p - 1);
                }
            } else {
                int p = clampPage(parsePositiveInt(t, 1), totalPages);
                selected.add(p - 1);
            }
        }
        if (selected.isEmpty()) {
            selected.add(0);
        }
        return new ArrayList<>(selected);
    }

    /**
     * Rasterizes the requested PDF pages into PNG images via Apache PDFBox.
     */
    private PreparedSheetPages rasterizePdf(Path pdfFile, String pageRange, Path workingDir, String fallbackTitle)
            throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdfFile.toFile())) {
            int totalPages = doc.getNumberOfPages();
            if (totalPages <= 0) {
                throw new IOException("PDF contains no pages: " + pdfFile.getFileName());
            }

            PDDocumentInformation info = doc.getDocumentInformation();
            String titleHint = (info != null && info.getTitle() != null && !info.getTitle().isBlank())
                    ? info.getTitle().trim()
                    : fallbackTitle;
            String authorHint = (info != null && info.getAuthor() != null && !info.getAuthor().isBlank())
                    ? info.getAuthor().trim()
                    : "";

            List<Integer> indices = parsePageRange(pageRange, totalPages);
            PDFRenderer renderer = new PDFRenderer(doc);
            List<Path> outImages = new ArrayList<>(indices.size());

            for (int pageIdx : indices) {
                BufferedImage rendered = renderer.renderImageWithDPI(pageIdx, DEFAULT_PDF_DPI, ImageType.RGB);
                BufferedImage normalized = scaleDownIfNeeded(rendered, MAX_IMAGE_DIMENSION);
                Path outPng = workingDir.resolve(String.format("page-%03d.png", pageIdx + 1));
                ImageIO.write(normalized, "png", outPng.toFile());
                outImages.add(outPng);
            }
            return new PreparedSheetPages(pdfFile, workingDir, outImages, totalPages, titleHint, authorHint);
        }
    }

    /**
     * Loads a single {@code .png} or {@code .jpg}/{@code .jpeg} sheet music image and writes a normalized PNG copy.
     */
    private PreparedSheetPages prepareSingleImage(Path imageFile, Path workingDir, String fallbackTitle)
            throws IOException {
        BufferedImage img = ImageIO.read(imageFile.toFile());
        if (img == null) {
            throw new IOException("Could not decode image file: " + imageFile.getFileName());
        }
        BufferedImage normalized = scaleDownIfNeeded(img, MAX_IMAGE_DIMENSION);
        Path outPng = workingDir.resolve("page-001.png");
        ImageIO.write(normalized, "png", outPng.toFile());
        return new PreparedSheetPages(imageFile, workingDir, List.of(outPng), 1, fallbackTitle, "");
    }

    /**
     * Scales an image down proportionally if its width or height exceeds {@code maxDimension}.
     */
    private static BufferedImage scaleDownIfNeeded(BufferedImage src, int maxDimension) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= maxDimension && h <= maxDimension && src.getType() == BufferedImage.TYPE_INT_RGB) {
            return src;
        }
        double scale = Math.min(1.0, (double) maxDimension / (double) Math.max(w, h));
        int targetW = Math.max(1, (int) Math.round(w * scale));
        int targetH = Math.max(1, (int) Math.round(h * scale));
        BufferedImage dst = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, targetW, targetH, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    /** Strips the last extension from a filename. */
    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** Parses a positive integer with fallback. */
    private static int parsePositiveInt(String s, int fallback) {
        try {
            return Math.max(1, Integer.parseInt(s));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Clamps a 1-based page number to {@code [1, totalPages]}. */
    private static int clampPage(int page, int totalPages) {
        return Math.max(1, Math.min(totalPages, page));
    }
}
