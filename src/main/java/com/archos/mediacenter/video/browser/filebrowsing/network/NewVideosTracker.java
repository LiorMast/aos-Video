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

package com.archos.mediacenter.video.browser.filebrowsing.network;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Decides when the page of a network folder has the folder scanned for videos that are not in the
 * library yet. Remembers the videos it asked for: the scanner leaves some files out (samples, folders
 * with a .nomedia file), which would otherwise start a scan each time their folder shows.
 */
final class NewVideosTracker {

    private final Set<String> mRequested = new HashSet<>();

    /**
     * @param nonIndexed the videos the page shows that are not in the library
     * @param scanning whether a scan is running already: ask again once it is done
     * @param folderIndexed whether the folder is an indexed one, only read if there is something to scan
     * @return whether to scan the folder now, in which case these videos count as asked for
     */
    boolean request(Collection<String> nonIndexed, boolean scanning, BooleanSupplier folderIndexed) {
        if (scanning || mRequested.containsAll(nonIndexed) || !folderIndexed.getAsBoolean()) return false;
        mRequested.addAll(nonIndexed);
        return true;
    }
}
