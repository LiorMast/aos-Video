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
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Tells whether a video's file name contains a category name as whole words, without case and in
 * any of their forms: "Git" matches "59-Introduction_to_Git_GitHub.mkv" but not "digital.mkv", and
 * "sit" matches "Sitting_Meditation.mkv" (see stem). Anything that is not a letter or a digit
 * separates words, so "Claude Code" matches "Claude_Code_Basics.mkv". The strings attached to a
 * category match anywhere in the file name instead (containsString), and so do its regular
 * expressions (regexMatches). Folder names are not looked at.
 */
public final class CategoryNameMatcher {

    // what a stem keeps at least, so that short words are left alone ("his", "use")
    private static final int MIN_STEM = 3;

    // how long a regular expression may look at one file name before it counts as not matching it
    static final long REGEX_TIMEOUT_MS = 50;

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
     * @return the words of s, lower case and stemmed, each between spaces (" claud code tip "), so that
     * a name is found as whole words with contains; "" when s has no word
     */
    public static String wordsKey(String s) {
        String words = normalize(s);
        if (words.isEmpty()) return "";
        StringBuilder key = new StringBuilder(words.length() + 2).append(' ');
        for (String word : words.split(" ")) key.append(stem(word)).append(' ');
        return key.toString();
    }

    /**
     * @return the word without its English ending, the same for the forms of a word: sits and sitting
     * give sit, codes, coded and coding give code, studies and studying give studi as study does.
     * Steps 1a, 1b, 1c and 5a of M.F. Porter's algorithm (1980), never leaving fewer than 3 letters.
     * Words that are not made of lower case a to z only (digits, accents, other scripts) stay as they are.
     */
    static String stem(String word) {
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c < 'a' || c > 'z') return word;
        }
        String w = word;
        // 1a: plurals (classes, ponies, ties, cats), not "ss" (class) nor "us" (status)
        if (w.endsWith("sses")) {
            if (w.length() - 2 >= MIN_STEM) w = cut(w, 2);
        } else if (w.endsWith("ies")) {
            if (w.length() - 2 >= MIN_STEM) w = cut(w, 2);
            else if (w.length() - 1 >= MIN_STEM) w = cut(w, 1);
        } else if (w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && w.length() - 1 >= MIN_STEM) {
            w = cut(w, 1);
        }
        // 1b: -eed, -ed, -ing
        if (w.endsWith("eed")) {
            if (measure(cut(w, 3)) > 0) w = cut(w, 1); // agreed, not need
        } else {
            String stem = w.endsWith("ed") ? cut(w, 2) : w.endsWith("ing") ? cut(w, 3) : null;
            if (stem != null && stem.length() >= MIN_STEM && hasVowel(stem)) { // not sing, red
                w = stem;
                if (w.endsWith("at") || w.endsWith("bl") || w.endsWith("iz")) {
                    w = w + 'e'; // created, troubled, sized
                } else if (doubleConsonant(w) && !w.endsWith("l") && !w.endsWith("s") && !w.endsWith("z")) {
                    if (w.length() - 1 >= MIN_STEM) w = cut(w, 1); // sitting, not added
                } else if (measure(w) == 1 && cvc(w)) {
                    w = w + 'e'; // coding
                }
            }
        }
        // 1c: study and studies alike
        if (w.endsWith("y") && w.length() - 1 >= MIN_STEM && hasVowel(cut(w, 1))) w = cut(w, 1) + 'i';
        // 5a: a silent e (course, movie), not that of a short word (code, site)
        if (w.endsWith("e") && w.length() - 1 >= MIN_STEM) {
            String stem = cut(w, 1);
            int m = measure(stem);
            if (m > 1 || (m == 1 && !cvc(stem))) w = stem;
        }
        return w;
    }

    private static String cut(String w, int letters) {
        return w.substring(0, w.length() - letters);
    }

    // a, e, i, o, u, and y after a consonant, are vowels
    private static boolean consonant(String w, int i) {
        switch (w.charAt(i)) {
            case 'a': case 'e': case 'i': case 'o': case 'u':
                return false;
            case 'y':
                return i == 0 || !consonant(w, i - 1);
            default:
                return true;
        }
    }

    private static boolean hasVowel(String w) {
        for (int i = 0; i < w.length(); i++) if (!consonant(w, i)) return true;
        return false;
    }

    // Porter's m: how many vowels-then-consonants sequences follow the leading consonants
    private static int measure(String w) {
        int n = w.length();
        int i = 0;
        while (i < n && consonant(w, i)) i++;
        int m = 0;
        while (i < n) {
            while (i < n && !consonant(w, i)) i++;
            if (i == n) break;
            while (i < n && consonant(w, i)) i++;
            m++;
        }
        return m;
    }

    private static boolean doubleConsonant(String w) {
        int n = w.length();
        return n >= 2 && w.charAt(n - 1) == w.charAt(n - 2) && consonant(w, n - 1);
    }

    // ends with consonant, vowel, consonant, the last one not w, x or y (hop, cod, not box)
    private static boolean cvc(String w) {
        int n = w.length();
        if (n < 3 || !consonant(w, n - 3) || consonant(w, n - 2) || !consonant(w, n - 1)) return false;
        char last = w.charAt(n - 1);
        return last != 'w' && last != 'x' && last != 'y';
    }

    /**
     * For searching categories by name: the name contains the query, without case, any separators
     * counting as one space ("claude co" and "claude_code" find "Claude Code"), or has other forms of
     * its whole words ("sitting" finds "Sit"). A blank query matches every name.
     */
    public static boolean nameContains(String categoryName, String query) {
        if (categoryName == null) return false;
        String words = query == null ? "" : normalize(query);
        if (words.isEmpty()) return true;
        return normalize(categoryName).contains(words) || wordsKey(categoryName).contains(wordsKey(query));
    }

    public static boolean matches(String categoryName, String path) {
        if (categoryName == null || path == null) return false;
        String name = wordsKey(categoryName);
        return !name.isEmpty() && wordsKey(fileName(path)).contains(name);
    }

    /**
     * @return s in lower case, every run of spaces, '_', '.' and '-' as one space, without them at the
     * ends; other characters are kept ("C#", "[HD]")
     */
    public static String fold(String s) {
        StringBuilder out = new StringBuilder(s.length());
        boolean separator = false;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (c == '_' || c == '.' || c == '-' || Character.isWhitespace(c)) {
                separator = true;
            } else {
                if (separator && out.length() > 0) out.append(' ');
                separator = false;
                out.appendCodePoint(c);
            }
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * For the strings attached to a category: the file name contains the string anywhere, even inside a
     * word, without case and with separators folded (see fold). A blank string matches nothing.
     */
    public static boolean containsString(String string, String path) {
        if (string == null || path == null) return false;
        String folded = fold(string);
        return !folded.isEmpty() && fold(fileName(path)).contains(folded);
    }

    /**
     * @return the file name of the path as the user reads it: a remote video's (a URI, whose file name
     * may be percent-encoded) decoded, unless it has a bad escape
     */
    public static String displayFileName(String path) {
        String name = fileName(path);
        return path.contains("://") ? LibraryLocations.decode(name) : name;
    }

    /** @return the regular expression, trimmed, matching without case, or null if it is blank or invalid */
    public static Pattern compileRegex(String regex) {
        if (regex == null || regex.trim().isEmpty()) return null;
        try {
            return Pattern.compile(regex.trim(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        } catch (PatternSyntaxException e) {
            return null;
        }
    }

    /**
     * For the regular expressions attached to a category: found anywhere in the file name (displayFileName;
     * ^ and $ anchor it to the whole name), folders not looked at. One that takes longer than
     * REGEX_TIMEOUT_MS on a name (catastrophic backtracking) doesn't match it.
     */
    public static boolean regexMatches(Pattern pattern, String path) {
        return path != null && regexMatchesName(pattern, displayFileName(path));
    }

    /** regexMatches, given the file name as displayFileName returns it */
    public static boolean regexMatchesName(Pattern pattern, String displayedName) {
        if (pattern == null || displayedName == null) return false;
        return find(pattern, displayedName, REGEX_TIMEOUT_MS);
    }

    static boolean find(Pattern pattern, CharSequence text, long timeoutMs) {
        try {
            return pattern.matcher(new Deadline(text, System.nanoTime() + timeoutMs * 1_000_000L)).find();
        } catch (RegexTimeout e) {
            return false;
        }
    }

    private static final class RegexTimeout extends RuntimeException {
        // thrown only to stop the regular expression: no stack trace to fill
        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    /** A text that stops the regular expression reading it once its time is up. */
    private static final class Deadline implements CharSequence {
        private final CharSequence mText;
        private final long mEndNanos;
        private int mReads;

        Deadline(CharSequence text, long endNanos) {
            mText = text;
            mEndNanos = endNanos;
        }

        @Override
        public char charAt(int index) {
            // the clock is read once every 1024 characters, as reading it costs more than a character
            if ((++mReads & 0x3FF) == 0 && System.nanoTime() > mEndNanos) throw new RegexTimeout();
            return mText.charAt(index);
        }

        @Override
        public int length() {
            return mText.length();
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new Deadline(mText.subSequence(start, end), mEndNanos);
        }

        @Override
        public String toString() {
            return mText.toString();
        }
    }
}
