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

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NewVideosTrackerTest {

    private static final List<String> ONE = Collections.singletonList("smb://nas/videos/one.mkv");
    private static final List<String> ONE_AND_TWO = Arrays.asList("smb://nas/videos/one.mkv", "smb://nas/videos/two.mkv");

    private final NewVideosTracker mTracker = new NewVideosTracker();

    @Test
    public void aNewVideoOfAnIndexedFolderIsRequested() {
        assertTrue(mTracker.request(ONE, false, () -> true));
    }

    @Test
    public void theSameVideosAreRequestedOnlyOnce() {
        mTracker.request(ONE_AND_TWO, false, () -> true);
        assertFalse(mTracker.request(ONE_AND_TWO, false, () -> true));
        assertFalse(mTracker.request(ONE, false, () -> true));
    }

    @Test
    public void anotherNewVideoIsRequestedNextToOldOnes() {
        mTracker.request(ONE, false, () -> true);
        assertTrue(mTracker.request(ONE_AND_TWO, false, () -> true));
    }

    @Test
    public void nothingIsRequestedWithoutNewVideos() {
        assertFalse(mTracker.request(Collections.emptyList(), false, () -> true));
    }

    @Test
    public void aFolderThatIsNotIndexedIsLeftAloneUntilItIs() {
        assertFalse(mTracker.request(ONE, false, () -> false));
        assertTrue(mTracker.request(ONE, false, () -> true));
    }

    @Test
    public void aRunningScanOnlyPutsTheRequestOff() {
        assertFalse(mTracker.request(ONE, true, () -> true));
        assertTrue(mTracker.request(ONE, false, () -> true));
    }
}
