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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
    public void aBlankSearchShowsEveryCategory() {
        assertTrue(CategoryNameMatcher.nameContains("Git", ""));
        assertTrue(CategoryNameMatcher.nameContains("Git", " _- "));
        assertTrue(CategoryNameMatcher.nameContains("Git", null));
    }

    @Test
    public void fileNameAndNormalize() {
        assertEquals("a b.mkv", CategoryNameMatcher.fileName("smb://nas/x/a b.mkv"));
        assertEquals("plain.mp4", CategoryNameMatcher.fileName("plain.mp4"));
        assertEquals("59 introduction to git github mkv", CategoryNameMatcher.normalize("59-Introduction_to__Git GitHub.mkv"));
        assertEquals("", CategoryNameMatcher.normalize(" _-. "));
    }
}
