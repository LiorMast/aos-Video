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

import com.archos.mediaprovider.video.VideoStore;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The locations of a library, local folders or remote ones (smb://, sftp://, ...), and what it takes to
 * find their videos in the media library: a video is in a location when its path (the _data column,
 * which is a plain path for a local file and the whole URI, without credentials, for a remote one)
 * starts with the location and a slash. Kept free of Android classes so it can be unit tested.
 */
public final class LibraryLocations {

    private LibraryLocations() {
    }

    /** What a library asks of the media library: a where clause and its arguments. */
    public static final class Selection {
        public final String where;
        public final String[] args;

        Selection(String where, String[] args) {
            this.where = where;
            this.args = args;
        }
    }

    /** @return true for a folder of the device (a path), false for a remote one (a URI) */
    public static boolean isLocal(String location) {
        return location != null && location.startsWith("/");
    }

    /**
     * @return the location the way the media library writes paths: a local folder as a plain path (a
     * file:// URI is decoded to one), a remote one as its URI without the credentials, and no
     * trailing slash; "" for a blank location
     */
    public static String normalize(String location) {
        if (location == null) return "";
        String s = location.trim();
        if (s.isEmpty()) return "";
        if (s.regionMatches(true, 0, "file://", 0, 7)) {
            s = decode(s.substring(7));
        } else {
            int scheme = s.indexOf("://");
            if (scheme > 0) {
                int authorityStart = scheme + 3;
                int authorityEnd = s.indexOf('/', authorityStart);
                if (authorityEnd < 0) authorityEnd = s.length();
                // user:password@host is not part of what the media library stores
                int at = s.lastIndexOf('@', authorityEnd - 1);
                if (at >= authorityStart) s = s.substring(0, authorityStart) + s.substring(at + 1);
            }
        }
        while (s.length() > 1 && s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /**
     * @param path a video's path, as the media library writes it (the _data column)
     * @return true if the video is in the location or one of its subfolders
     */
    public static boolean contains(String location, String path) {
        String prefix = prefix(location);
        return !prefix.isEmpty() && path != null && path.startsWith(prefix);
    }

    /** @return what the path of every video of the location starts with; "" for a blank location */
    static String prefix(String location) {
        String normalized = normalize(location);
        if (normalized.isEmpty()) return "";
        return normalized.endsWith("/") ? normalized : normalized + "/";
    }

    /**
     * @return the where clause matching the videos of any of the locations, to AND with the other
     * conditions of a query on the video table; it matches nothing for no location
     */
    public static Selection selection(Collection<String> locations) {
        List<String> prefixes = new ArrayList<>();
        for (String location : locations) {
            String prefix = prefix(location);
            if (!prefix.isEmpty() && !prefixes.contains(prefix)) prefixes.add(prefix);
        }
        if (prefixes.isEmpty()) return new Selection("0", new String[0]);
        // substr compares exact characters and needs no escaping, unlike LIKE (a remote path is
        // percent-encoded, with many %). Its length counts characters, not UTF-16 units.
        StringBuilder where = new StringBuilder("(");
        String[] args = new String[prefixes.size()];
        for (int i = 0; i < args.length; i++) {
            String prefix = prefixes.get(i);
            if (i > 0) where.append(" OR ");
            where.append("substr(").append(VideoStore.MediaColumns.DATA).append(", 1, ")
                    .append(prefix.codePointCount(0, prefix.length())).append(") = ?");
            args[i] = prefix;
        }
        return new Selection(where.append(')').toString(), args);
    }

    // '+' is a plus in a path, unlike in a form; s is kept as it is when it has a bad escape
    static String decode(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return s;
        }
    }
}
