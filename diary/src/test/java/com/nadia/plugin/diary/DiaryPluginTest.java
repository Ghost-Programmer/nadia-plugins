package com.nadia.plugin.diary;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nadia.app.plugin.api.NadiaLanguageExtension;
import com.nadia.app.plugin.api.NadiaPluginContext;
import com.nadia.plugin.diary.model.DiaryEntry;
import com.nadia.plugin.diary.service.DiaryVoicePlayer;
import com.nadia.plugin.diary.service.TherapistSpeechSanitizer;
import com.nadia.plugin.diary.storage.DiaryStorageRepository;
import com.nadia.plugin.diary.tool.DiaryTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests verifying per-user diary isolation, Markdown persistence, complete Therapist
 * conversation recording, AI tool behavior, and 5-language i18n key parity for the {@code diary} plugin.
 */
class DiaryPluginTest {

    /** Shared JSON parser for asserting tool payloads. */
    private final ObjectMapper mapper = new ObjectMapper();

    /** Temporary directory isolating filesystem state for each test method. */
    @TempDir
    Path tempDir;

    /** Mocked host context simulating Nadia's active user profile. */
    private NadiaPluginContext mockContext;

    /** Tool extension instance under test. */
    private DiaryTool diaryTool;

    /**
     * Initializes an isolated {@link DiaryRuntime} and {@link DiaryTool} before each test.
     */
    @BeforeEach
    void setUp() {
        mockContext = mock(NadiaPluginContext.class);
        when(mockContext.getCurrentUserId()).thenReturn("alice-123");
        when(mockContext.getCurrentUserName()).thenReturn("Alice");
        DiaryRuntime.getInstance().initializeForTest(mockContext, tempDir);
        diaryTool = new DiaryTool();
    }

    /**
     * Verifies that diary entries are strictly isolated per user and that both JSON and Markdown
     * files are persisted cleanly on disk.
     */
    @Test
    void testPerUserIsolationAndMarkdownPersistence() {
        DiaryStorageRepository repo = DiaryRuntime.getInstance().getStorage();
        String today = LocalDate.now().toString();

        DiaryEntry aliceEntry = repo.loadOrCreateEntry("alice-123", "Alice", today);
        aliceEntry.personalMarkdown = "# Morning Reflection\nFelt energized after a long walk.";
        repo.saveEntry(aliceEntry);

        DiaryEntry bobEntry = repo.loadOrCreateEntry("bob-456", "Bob", today);
        bobEntry.personalMarkdown = "Work deadline was stressful today.";
        repo.saveEntry(bobEntry);

        DiaryEntry reloadedAlice = repo.loadEntry("alice-123", today);
        DiaryEntry reloadedBob = repo.loadEntry("bob-456", today);

        assertNotNull(reloadedAlice);
        assertNotNull(reloadedBob);
        assertTrue(reloadedAlice.personalMarkdown.contains("Morning Reflection"));
        assertFalse(reloadedAlice.personalMarkdown.contains("stressful"));
        assertTrue(reloadedBob.personalMarkdown.contains("stressful"));
        assertNull(repo.loadEntry("charlie-789", today));

        Path aliceMd = tempDir.resolve("users").resolve("alice-123").resolve(today + ".md");
        assertTrue(Files.isRegularFile(aliceMd), "Combined Markdown mirror should be written alongside JSON");
    }

    /**
     * Verifies that full Therapist conversation turns are recorded in order and included in the
     * unified Markdown rendering and {@code getDiaryConversationHistory} tool output.
     */
    @Test
    void testFullConversationRecordingAndRetrieval() throws Exception {
        DiaryStorageRepository repo = DiaryRuntime.getInstance().getStorage();
        String today = LocalDate.now().toString();
        String sessionId = DiaryRuntime.buildTherapistSessionId("alice-123", today);

        repo.appendConversationTurn("alice-123", "Alice", today, "Therapist",
                "Reminder: I am an AI Staff member, not a licensed therapist. How are you feeling today?", sessionId);
        repo.appendConversationTurn("alice-123", "Alice", today, "Alice",
                "I have been feeling anxious about upcoming changes.", sessionId);
        repo.appendConversationTurn("alice-123", "Alice", today, "Therapist",
                "Thank you for sharing that. What part of the change feels most overwhelming right now?", sessionId);

        String historyJson = diaryTool.getDiaryConversationHistory("today", null);
        JsonNode history = mapper.readTree(historyJson);
        assertEquals("OK", history.get("status").asText());
        assertEquals(3, history.get("turnCount").asInt());
        assertEquals("Therapist", history.get("conversationTurns").get(0).get("speaker").asText());
        assertEquals("Alice", history.get("conversationTurns").get(1).get("speaker").asText());
        assertEquals("Therapist", history.get("conversationTurns").get(2).get("speaker").asText());

        DiaryEntry loaded = repo.loadEntry("alice-123", today);
        String combined = loaded.toCombinedMarkdown();
        assertTrue(combined.contains("## Therapist Conversation Log"));
        assertTrue(combined.contains("feeling anxious about upcoming changes"));
    }

    /**
     * Verifies {@code getPreviousDayDiaryEntries} returns entries across all users for yesterday
     * so the Therapist nightly cron job can screen every user who wrote or talked the day before.
     */
    @Test
    void testPreviousDayScreeningAcrossAllUsers() throws Exception {
        DiaryStorageRepository repo = DiaryRuntime.getInstance().getStorage();
        String yesterday = LocalDate.now().minusDays(1).toString();

        repo.appendPersonalNote("alice-123", "Alice", yesterday, "Had a calm evening reading.");
        repo.appendConversationTurn("bob-456", "Bob", yesterday, "Bob", "Feeling hopeless today.", "sess-bob");

        String json = diaryTool.getPreviousDayDiaryEntries(null);
        JsonNode root = mapper.readTree(json);
        assertEquals("OK", root.get("status").asText());
        assertEquals(yesterday, root.get("date").asText());
        assertTrue(root.get("hasEntries").asBoolean());
        assertEquals(2, root.get("entryCount").asInt());
    }

    /**
     * Verifies AI tool operations: {@code appendDiaryNote}, {@code getDiaryEntry},
     * {@code listDiaryEntries}, and {@code searchDiaryEntries}.
     */
    @Test
    void testAiDiaryTools() throws Exception {
        String today = LocalDate.now().toString();
        String appendJson = diaryTool.appendDiaryNote("Practiced breathing exercises for 10 minutes.", today, null);
        assertEquals("OK", mapper.readTree(appendJson).get("status").asText());

        JsonNode entry = mapper.readTree(diaryTool.getDiaryEntry(today, null));
        assertEquals("OK", entry.get("status").asText());
        assertTrue(entry.get("personalMarkdown").asText().contains("breathing exercises"));

        JsonNode list = mapper.readTree(diaryTool.listDiaryEntries(null, null, null, 10));
        assertEquals(1, list.get("count").asInt());

        JsonNode search = mapper.readTree(diaryTool.searchDiaryEntries("breathing", null));
        assertEquals(1, search.get("count").asInt());
    }

    /**
     * Verifies that {@link DiaryStorageRepository#deleteEntry(String, String)} removes both the
     * JSON entry and Markdown mirror for the target user without affecting other users.
     */
    @Test
    void testDeleteEntryRemovesJsonAndMarkdownOnlyForTargetUser() {
        DiaryStorageRepository repo = DiaryRuntime.getInstance().getStorage();
        String today = LocalDate.now().toString();

        repo.appendPersonalNote("alice-123", "Alice", today, "Alice private note.");
        repo.appendPersonalNote("bob-456", "Bob", today, "Bob private note.");

        assertTrue(repo.deleteEntry("alice-123", today));
        assertNull(repo.loadEntry("alice-123", today));
        assertFalse(Files.exists(tempDir.resolve("users").resolve("alice-123").resolve(today + ".md")));
        assertNotNull(repo.loadEntry("bob-456", today));
        assertFalse(repo.deleteEntry("alice-123", today));
    }

    /**
     * Verifies that {@link TherapistSpeechSanitizer#stripDisclaimerForSpeech(String)} omits the
     * routine AI Staff / not-a-professional-therapist reminder while preserving the Therapist's
     * empathetic dialogue, questions, and urgent crisis hotline resources.
     */
    @Test
    void testSpeechSanitizerStripsDisclaimerButPreservesResponseAndCrisisHotlines() {
        String reply = """
                > *Reminder: I am an AI Staff member, not a licensed professional therapist or medical doctor. Please seek support from a qualified mental health or healthcare professional whenever you need clinical care.*

                Thank you for sharing how heavy this week has felt. When that tension shows up, what thoughts tend to come first?
                """;

        String spoken = TherapistSpeechSanitizer.stripDisclaimerForSpeech(reply);
        assertFalse(spoken.toLowerCase().contains("ai staff member"));
        assertFalse(spoken.toLowerCase().contains("not a licensed"));
        assertTrue(spoken.contains("Thank you for sharing how heavy this week has felt."));
        assertTrue(spoken.contains("what thoughts tend to come first?"));

        String crisisReply = """
                I hear how much pain you are carrying right now. Please call or text 988 for the Suicide & Crisis Lifeline, or call 911 if you are in immediate danger.
                Reminder: I am an AI Staff member and not a professional therapist. Seek professional help if needed.
                """;
        String crisisSpoken = TherapistSpeechSanitizer.stripDisclaimerForSpeech(crisisReply);
        assertTrue(crisisSpoken.contains("988"));
        assertTrue(crisisSpoken.contains("911"));
        assertFalse(crisisSpoken.toLowerCase().contains("ai staff member"));

        // Verify real-world curly quotes, em-dashes, and "Please reach out to a licensed..." phrasing
        String realReply = "That makes complete sense\u2014it\u2019s healthy to notice fatigue.\n\n"
                + "> *Reminder: I am an AI Staff member, not a licensed professional therapist, psychologist, or medical doctor. "
                + "Our conversations are for supportive reflection only and do not constitute clinical diagnosis, medical advice, or professional therapy. "
                + "Please reach out to a licensed mental health professional or qualified healthcare provider whenever you need clinical care.*\n\n"
                + "What made yesterday so busy?";
        String realSpoken = TherapistSpeechSanitizer.stripDisclaimerForSpeech(realReply);
        assertFalse(realSpoken.toLowerCase().contains("reach out to a licensed"));
        assertFalse(realSpoken.toLowerCase().contains("supportive reflection only"));
        assertFalse(realSpoken.contains("\u2019"));
        assertTrue(realSpoken.contains("it's healthy to notice fatigue."));
        assertTrue(realSpoken.contains("What made yesterday so busy?"));
    }

    /**
     * Verifies per-staff voice inheritance: Therapist-specific overrides take precedence over
     * {@code Default}, and clearing the override falls back to {@code Default}.
     */
    @Test
    void testPerStaffVoiceResolutionAndDefaultInheritance() {
        NadiaPluginContext ctx = mock(NadiaPluginContext.class);
        when(ctx.getProperty("nadia.prop.staff.therapist.voice.name", "")).thenReturn("");
        when(ctx.getProperty("nadia.prop.staff.default.voice.name", "")).thenReturn("Microsoft David Desktop");
        when(ctx.getProperty("nadia.prop.staff.therapist.voice.rate", "")).thenReturn("");
        when(ctx.getProperty("nadia.prop.staff.default.voice.rate", "")).thenReturn("2");

        // Inherits Default when Therapist has no override
        assertEquals("Microsoft David Desktop", DiaryVoicePlayer.resolveVoiceNameForStaff(ctx, "Therapist"));
        assertEquals(2, DiaryVoicePlayer.resolveVoiceRateForStaff(ctx, "Therapist"));

        // Uses Therapist-specific override when configured
        when(ctx.getProperty("nadia.prop.staff.therapist.voice.name", "")).thenReturn("Microsoft Zira Desktop");
        when(ctx.getProperty("nadia.prop.staff.therapist.voice.rate", "")).thenReturn("-1");
        assertEquals("Microsoft Zira Desktop", DiaryVoicePlayer.resolveVoiceNameForStaff(ctx, "Therapist"));
        assertEquals(-1, DiaryVoicePlayer.resolveVoiceRateForStaff(ctx, "Therapist"));
    }

    /**
     * Verifies 100% key parity across all 5 bundled i18n property files for the {@code diary} plugin.
     */
    @Test
    void testI18nBundlesHaveFullKeyParity() {
        List<String> locales = List.of("en_US", "en_GB", "es", "de", "fr");
        Map<String, String> baseline = loadBundle("en_US");
        assertFalse(baseline.isEmpty(), "Baseline en_US bundle must not be empty");
        Set<String> expectedKeys = baseline.keySet();

        for (String locale : locales) {
            Map<String, String> props = loadBundle(locale);
            assertEquals(expectedKeys, props.keySet(),
                    "Locale bundle messages_" + locale + ".properties must match en_US keys exactly");
        }
    }

    /**
     * Loads a UTF-8 plugin i18n resource bundle from the test classpath.
     *
     * @param locale locale suffix (e.g., {@code "en_US"}, {@code "es"})
     * @return loaded key-value map
     */
    private Map<String, String> loadBundle(String locale) {
        String resource = "i18n/messages_" + locale + ".properties";
        return NadiaLanguageExtension.loadUtf8Properties(getClass().getClassLoader(), resource);
    }
}
