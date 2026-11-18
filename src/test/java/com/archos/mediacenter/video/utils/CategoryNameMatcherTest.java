// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.archos.mediacenter.video.utils;

import org.junit.Test;

import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CategoryNameMatcherTest {

    private static final String DIR = "/storage/emulated/0/Claude Code Course/06-Claude_Code_Basics/";

    @Test
    public void matchesWholeWordsWhateverTheSeparator() {
        assertTrue(CategoryNameMatcher.matches("Git", DIR + "59-Introduction_to_Git_GitHub.mkv"));
        assertTrue(CategoryNameMatcher.matches("Git", DIR + "68-Git_GitHub_Setup.mkv"));
        assertTrue(CategoryNameMatcher.matches("git", "smb://nas/videos/git-basics.mp4"));
        assertTrue(CategoryNameMatcher.matches("Git", "smb://nas/videos/Learn Git now.mp4"));
        assertTrue(CategoryNameMatcher.matches("Claude", DIR + "71-The_Claude.md_File_Your_Project_s_Memory.mkv"));
    }

    @Test
    public void doesNotMatchInsideAWord() {
        assertFalse(CategoryNameMatcher.matches("Git", "smb://nas/videos/digital_cameras.mkv"));
        assertFalse(CategoryNameMatcher.matches("Git", DIR + "59-Introduction_to_GitHub.mkv"));
        assertFalse(CategoryNameMatcher.matches("AI", "smb://nas/videos/Explain_Containers.mkv"));
    }

    @Test
    public void ignoresCase() {
        assertTrue(CategoryNameMatcher.matches("CLAUDE", DIR + "53-Introduction_What_is_Claude_Code.mkv"));
        assertTrue(CategoryNameMatcher.matches("été", "/storage/emulated/0/Movies/L_ÉTÉ_INDIEN.mp4"));
        assertTrue(CategoryNameMatcher.matches("Straße", "/storage/emulated/0/Movies/Die_STRASSE_Straße.mp4"));
    }

    @Test
    public void multiWordNamesMatchAcrossSeparators() {
        assertTrue(CategoryNameMatcher.matches("Claude Code", DIR + "53-Introduction_What_is_Claude_Code.mkv"));
        assertTrue(CategoryNameMatcher.matches("claude_code", DIR + "61-Setting_Up_Claude_Code_in_Cursor.mkv"));
        assertFalse(CategoryNameMatcher.matches("Claude Code", DIR + "56-Claude_Desktop_App.mkv"));
    }

    @Test
    public void folderNamesDoNotCount() {
        assertFalse(CategoryNameMatcher.matches("Claude", DIR + "59-Introduction_to_Git_GitHub.mkv"));
        assertFalse(CategoryNameMatcher.matches("Course", DIR + "54-Claude_Code_Installation_macOS.mkv"));
    }

    @Test
    public void blankNamesNeverMatch() {
        assertFalse(CategoryNameMatcher.matches("", DIR + "a.mkv"));
        assertFalse(CategoryNameMatcher.matches("  _-. ", DIR + "a b.mkv"));
        assertFalse(CategoryNameMatcher.matches(null, DIR + "a.mkv"));
        assertFalse(CategoryNameMatcher.matches("a", null));
    }

    @Test
    public void searchFindsNamesContainingTheQuery() {
        assertTrue(CategoryNameMatcher.nameContains("Git", "gi"));
        assertTrue(CategoryNameMatcher.nameContains("Git", "GIT"));
        assertTrue(CategoryNameMatcher.nameContains("Courses", "urs")); // inside a word, unlike file names
        assertTrue(CategoryNameMatcher.nameContains("Claude Code", "claude co"));
        assertTrue(CategoryNameMatcher.nameContains("Claude Code", "claude_code"));
        assertTrue(CategoryNameMatcher.nameContains("Claude Code", "  Claude   Code "));
        assertTrue(CategoryNameMatcher.nameContains("Été indien", "ÉTÉ"));
        assertFalse(CategoryNameMatcher.nameContains("Git", "github"));
        assertFalse(CategoryNameMatcher.nameContains("AWS", "zzz"));
        assertFalse(CategoryNameMatcher.nameContains(null, "a"));
    }

    @Test
    public void searchFindsOtherFormsOfTheName() {
        assertTrue(CategoryNameMatcher.nameContains("Sit", "sitting"));
        assertTrue(CategoryNameMatcher.nameContains("Course", "Courses"));
        assertTrue(CategoryNameMatcher.nameContains("Nova Testing", "nova tests"));
        assertFalse(CategoryNameMatcher.nameContains("Sit", "site"));
        assertFalse(CategoryNameMatcher.nameContains("Sit", "sitt")); // forms of whole words only
    }

    @Test
    public void aBlankSearchShowsEveryCategory() {
        assertTrue(CategoryNameMatcher.nameContains("Git", ""));
        assertTrue(CategoryNameMatcher.nameContains("Git", " _- "));
        assertTrue(CategoryNameMatcher.nameContains("Git", null));
    }

    private static void assertStem(String stem, String... words) {
        for (String word : words) assertEquals(word, stem, CategoryNameMatcher.stem(word));
    }

    @Test
    public void theFormsOfAWordHaveOneStem() {
        assertStem("sit", "sit", "sits", "sitting");
        assertStem("code", "code", "codes", "coding", "coded");
        assertStem("cours", "course", "courses");
        assertStem("studi", "study", "studies", "studying", "studied");
        assertStem("box", "box", "boxes");
        assertStem("movi", "movie", "movies");
        assertStem("api", "api", "apis");
        assertStem("tie", "tie", "ties");
        assertStem("run", "run", "runs", "running");
        assertStem("test", "test", "tests", "testing", "tested");
        assertStem("set", "set", "sets", "setting", "settings");
        assertStem("plai", "play", "plays", "playing", "played");
        assertStem("day", "day", "days");
        assertStem("class", "class", "classes");
        assertStem("hope", "hope", "hoping");
        assertStem("hop", "hop", "hopping");
        assertStem("creat", "create", "creates", "creating", "created");
    }

    @Test
    public void stemLeavesOtherWordsAlone() {
        for (String word : new String[]{"site", "visit", "situation", "github", "status", "his", "its", "was", "use",
                "add", "sing", "thing", "string", "going", "need", "install", "installation", "creation", "s01e02", "1080p",
                "été", "straße", "a", ""})
            assertEquals(word, word, CategoryNameMatcher.stem(word));
    }

    @Test
    public void matchesOtherFormsOfTheWords() {
        assertTrue(CategoryNameMatcher.matches("sit", "smb://nas/yoga/Sitting_Meditation.mkv"));
        assertTrue(CategoryNameMatcher.matches("Sitting", "smb://nas/yoga/how-to-sit.mp4"));
        assertTrue(CategoryNameMatcher.matches("Course", "smb://nas/x/Courses_Intro.mkv"));
        assertTrue(CategoryNameMatcher.matches("Claude Code", DIR + "Claude_Coding_Tips.mkv"));
        assertTrue(CategoryNameMatcher.matches("Movies", "/storage/emulated/0/Movies/movie_night.mp4"));
        // still whole words
        assertFalse(CategoryNameMatcher.matches("sit", "smb://nas/travel/Visit_Paris.mkv"));
        assertFalse(CategoryNameMatcher.matches("sit", "smb://nas/web/Site_Tour.mkv"));
        assertFalse(CategoryNameMatcher.matches("sit", "smb://nas/web/situation_room.mkv"));
        assertFalse(CategoryNameMatcher.matches("AI", "smb://nas/x/aim_high.mkv"));
    }

    @Test
    public void stringsMatchAnywhereInTheFileName() {
        assertTrue(CategoryNameMatcher.containsString("sit", "smb://nas/travel/Visit_Paris.mkv")); // inside a word
        assertTrue(CategoryNameMatcher.containsString("GITHUB", DIR + "59-Introduction_to_Git_GitHub.mkv"));
        assertTrue(CategoryNameMatcher.containsString("claude code", DIR + "61-Setting_Up_Claude_Code_in_Cursor.mkv"));
        assertTrue(CategoryNameMatcher.containsString("claude_code", "smb://nas/x/Claude.Code.Tips.mkv"));
        assertTrue(CategoryNameMatcher.containsString("C#", "smb://nas/dev/Learn_C#_Basics.mkv"));
        assertFalse(CategoryNameMatcher.containsString("C#", "smb://nas/dev/Learn_C_Basics.mkv"));
        assertTrue(CategoryNameMatcher.containsString("s01", "smb://nas/tv/Show.S01E02.mkv"));
        assertFalse(CategoryNameMatcher.containsString("course", DIR + "54-Claude_Code_Installation_macOS.mkv")); // folder
        assertFalse(CategoryNameMatcher.containsString(" _-. ", DIR + "a b.mkv"));
        assertFalse(CategoryNameMatcher.containsString("", DIR + "a.mkv"));
        assertFalse(CategoryNameMatcher.containsString(null, DIR + "a.mkv"));
        assertFalse(CategoryNameMatcher.containsString("a", null));
        assertEquals("claude code c#", CategoryNameMatcher.fold("  Claude__Code - C# "));
    }

    @Test
    public void fileNameAndNormalize() {
        assertEquals("a b.mkv", CategoryNameMatcher.fileName("smb://nas/x/a b.mkv"));
        assertEquals("plain.mp4", CategoryNameMatcher.fileName("plain.mp4"));
        assertEquals("59 introduction to git github mkv", CategoryNameMatcher.normalize("59-Introduction_to__Git GitHub.mkv"));
        assertEquals("", CategoryNameMatcher.normalize(" _-. "));
    }

    @Test
    public void regularExpressionsAreCheckedAndMatchedWithoutCase() {
        assertNull(CategoryNameMatcher.compileRegex("s0[1-"));
        assertNull(CategoryNameMatcher.compileRegex("   "));
        assertNull(CategoryNameMatcher.compileRegex(null));

        Pattern seasons = CategoryNameMatcher.compileRegex(" s0[1-3]e\\d\\d ");
        assertTrue("anywhere, without case", CategoryNameMatcher.regexMatches(seasons, "/storage/tv/Show.S02E05.mkv"));
        assertFalse(CategoryNameMatcher.regexMatches(seasons, "/storage/tv/Show.S04E05.mkv"));
        assertFalse("folders are not looked at", CategoryNameMatcher.regexMatches(seasons, "/storage/S01E01/Show.mkv"));
        Pattern anchored = CategoryNameMatcher.compileRegex("^show");
        assertTrue(CategoryNameMatcher.regexMatches(anchored, "/tv/Show.mkv"));
        assertFalse(CategoryNameMatcher.regexMatches(anchored, "/tv/My Show.mkv"));
        assertTrue("case outside ASCII", CategoryNameMatcher.regexMatches(CategoryNameMatcher.compileRegex("été"), "/x/ÉTÉ.mkv"));
        assertFalse(CategoryNameMatcher.regexMatches(null, "/tv/Show.mkv"));
        assertFalse(CategoryNameMatcher.regexMatches(anchored, null));
    }

    @Test
    public void aRemoteFileNameIsReadDecoded() {
        assertEquals("Head Under Heels.mp4", CategoryNameMatcher.displayFileName("smb://nas/a%20b/Head%20Under%20Heels.mp4"));
        assertEquals("a plus stays a plus", "C++ basics.mkv", CategoryNameMatcher.displayFileName("smb://nas/C++%20basics.mkv"));
        assertEquals("a bad escape leaves it as it is", "100%.mkv", CategoryNameMatcher.displayFileName("smb://nas/100%.mkv"));
        assertEquals("a local path is not encoded", "a%20b.mkv", CategoryNameMatcher.displayFileName("/storage/a%20b.mkv"));
        assertTrue(CategoryNameMatcher.regexMatches(CategoryNameMatcher.compileRegex("^head under heels"),
                "smb://nas/Head%20Under%20Heels.mp4"));
    }

    @Test
    public void aRegularExpressionTakingTooLongDoesNotMatch() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 5000; i++) text.append('a');
        Pattern last = Pattern.compile("a$");
        assertTrue("in time", CategoryNameMatcher.find(last, text, 10_000));
        assertFalse("out of time: reading thousands of characters takes longer than nothing",
                CategoryNameMatcher.find(last, text, 0));

        // catastrophic backtracking stops at the deadline
        Pattern evil = CategoryNameMatcher.compileRegex("(a|aa)+$");
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 60; i++) name.append('a');
        name.append('!');
        long start = System.nanoTime();
        assertFalse(CategoryNameMatcher.find(evil, name, CategoryNameMatcher.REGEX_TIMEOUT_MS));
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000);
    }
}
