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

package com.archos.mediacenter.video.recommendations;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SavedPicturesTest {

    @Rule
    public final TemporaryFolder mFolder = new TemporaryFolder();
    private RecordFile mFile;
    private final List<File> mThumbnails = new ArrayList<>();
    private final AtomicInteger mRead = new AtomicInteger();

    @Before
    public void setUp() throws IOException {
        mFile = new RecordFile(new File(mFolder.getRoot(), "pictures"));
        for (int i = 0; i < 5; i++) mThumbnails.add(mFolder.newFile(i + ".jpg"));
    }

    private Map<String, byte[]> read() {
        mRead.set(0);
        return SavedPictures.read(mThumbnails, mFile, file -> {
            mRead.incrementAndGet();
            return file.getName().equals("3.jpg") ? null : new byte[]{(byte) file.getName().charAt(0)};
        }, (done, total) -> { });
    }

    @Test
    public void eachThumbnailIsReadOnce() throws IOException {
        Map<String, byte[]> pictures = read();
        assertEquals(5, mRead.get());
        assertArrayEquals(new byte[]{'2'}, pictures.get("2.jpg"));
        assertFalse("not a picture", pictures.containsKey("3.jpg"));
        mThumbnails.add(mFolder.newFile("9.jpg"));
        pictures = read();
        assertEquals("the new one", 1, mRead.get());
        assertArrayEquals(new byte[]{'2'}, pictures.get("2.jpg"));
        assertArrayEquals(new byte[]{'9'}, pictures.get("9.jpg"));
        assertFalse(pictures.containsKey("3.jpg"));
    }

    @Test
    public void aThumbnailThatIsNotThereIsLookedForAgain() throws IOException {
        File later = new File(mFolder.getRoot(), "7.jpg");
        mThumbnails.add(later);
        assertFalse(read().containsKey("7.jpg"));
        assertTrue(later.createNewFile());
        assertTrue(read().containsKey("7.jpg"));
        assertEquals(1, mRead.get());
    }

    @Test
    public void thePicturesOfThumbnailsLongGoneAreDropped() throws IOException {
        for (int i = 0; i < 1500; i++) mFile.append(Collections.singletonMap("old" + i, new byte[1]));
        read();
        assertEquals(5, mFile.read().size());
        read();
        assertEquals(0, mRead.get());
    }
}
