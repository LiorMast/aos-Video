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

import java.util.Locale;

/**
 * Tells whether a video's file name contains a category name as whole words, without case:
 * "Git" matches "59-Introduction_to_Git_GitHub.mkv" but not "digital.mkv". Anything that is not
 * a letter or a digit separates words, so "Claude Code" matches "Claude_Code_Basics.mkv".
 * Folder names are not looked at.
 */
public final class CategoryNameMatcher {

    private CategoryNameMatcher() {
    }

    /** @return the last segment of the path */
    public static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** @return the words of s, lower case, separated by single spaces */
    public static String normalize(String s) {
        StringBuilder out = new StringBuilder(s.length());
        boolean separator = false;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isLetterOrDigit(c)) {
                if (separator && out.length() > 0) out.append(' ');
                separator = false;
                out.appendCodePoint(c);
            } else {
                separator = true;
            }
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * For searching categories by name: the name contains the query, without case, any separators
     * counting as one space ("claude co" and "claude_code" find "Claude Code"). A blank query
     * matches every name.
     */
    public static boolean nameContains(String categoryName, String query) {
        if (categoryName == null) return false;
        String words = query == null ? "" : normalize(query);
        return words.isEmpty() || normalize(categoryName).contains(words);
    }

    public static boolean matches(String categoryName, String path) {
        if (categoryName == null || path == null) return false;
        String name = normalize(categoryName);
        if (name.isEmpty()) return false;
        return (" " + normalize(fileName(path)) + " ").contains(" " + name + " ");
    }
}
