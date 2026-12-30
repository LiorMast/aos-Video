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

import com.archos.filecorelibrary.FileEditor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
public class FileSourceTest {

    @Rule
    public final TemporaryFolder mFolder = new TemporaryFolder();
    // where the file was opened
    private final List<Long> mOpened = new ArrayList<>();
    private int mClosed;

    // its bytes are 0, 1, 2...
    private final FileEditor mFile = new FileEditor(null) {
        @Override
        public InputStream getInputStream() {
            throw new AssertionError("from the start only");
        }

        @Override
        public InputStream getInputStream(long from) {
            mOpened.add(from);
            byte[] bytes = new byte[100];
            for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) i;
            return new ByteArrayInputStream(bytes, (int) from, bytes.length) {
                @Override
                public synchronized long skip(long count) {
                    return super.skip(Math.min(count, 7)); // as much as it likes to
                }

                @Override
                public void close() {
                    mClosed++;
                }
            };
        }

        @Override
        public boolean exists() {
            return true;
        }
    };

    private static byte[] read(FileSource source, long position, int count) throws IOException {
        byte[] buffer = new byte[count];
        return Arrays.copyOf(buffer, Math.max(0, source.readAt(position, buffer, count)));
    }

    @Test
    public void onlyGoingBackOpensTheFileAgain() throws IOException {
        FileSource source = new FileSource(mFile, 100);
        assertArrayEquals(new byte[]{0, 1, 2}, read(source, 0, 3));
        assertArrayEquals(new byte[]{3, 4}, read(source, 3, 2));
        assertArrayEquals(new byte[]{50, 51}, read(source, 50, 2));
        assertEquals(Arrays.asList(0L), mOpened);
        assertArrayEquals(new byte[]{20}, read(source, 20, 1));
        assertEquals(Arrays.asList(0L, 20L), mOpened);
        assertEquals("the first one is not left open", 1, mClosed);
        source.close();
        source.close();
        assertEquals(2, mClosed);
    }

    @Test
    public void theEndIsToldApartFromWhatIsBeyondIt() throws IOException {
        FileSource source = new FileSource(mFile, 100);
        assertArrayEquals(new byte[]{98, 99}, read(source, 98, 10));
        assertEquals(-1, source.readAt(100, new byte[10], 10));
        assertThrows(IOException.class, () -> source.readAt(200, new byte[10], 10));
    }

    @Test
    public void aPathOnTheDeviceIsNotAUrl() throws IOException {
        File file = mFolder.newFile("50% #1.mp4");
        Files.write(file.toPath(), new byte[]{1, 2, 3});
        try (FileSource source = FileSource.open(RuntimeEnvironment.getApplication(), file.getPath())) {
            assertEquals(3, source.size);
            assertArrayEquals(new byte[]{2, 3}, read(source, 1, 2));
        }
        assertThrows(IOException.class, () -> FileSource.open(RuntimeEnvironment.getApplication(), file.getPath() + ".not there"));
    }
}
