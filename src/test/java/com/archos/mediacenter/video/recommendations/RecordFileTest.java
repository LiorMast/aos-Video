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
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RecordFileTest {

    @Rule
    public final TemporaryFolder mFolder = new TemporaryFolder();
    private File mFile;
    private RecordFile mRecords;

    @Before
    public void setUp() {
        mFile = new File(new File(mFolder.getRoot(), "not there yet"), "records");
        mRecords = new RecordFile(mFile);
    }

    private static Map<String, byte[]> record(String key, int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) values[i];
        return Collections.singletonMap(key, bytes);
    }

    @Test
    public void whatIsAddedIsReadAgainTheLastOneOfAKeyCounts() throws IOException {
        assertTrue(mRecords.read().isEmpty());
        mRecords.append(record("a", 1, 2, 200));
        mRecords.append(record("é.jpg", 3));
        mRecords.append(record("a", 4));
        mRecords.append(record("none"));
        Map<String, byte[]> read = new RecordFile(mFile).read();
        assertEquals(new HashSet<>(Arrays.asList("a", "é.jpg", "none")), read.keySet());
        assertArrayEquals(new byte[]{4}, read.get("a"));
        assertArrayEquals(new byte[]{3}, read.get("é.jpg"));
        assertArrayEquals(new byte[0], read.get("none"));
    }

    @Test
    public void writingReplacesEverything() throws IOException {
        mRecords.append(record("a", 1));
        mRecords.write(record("b", 2));
        assertEquals(Collections.singleton("b"), mRecords.read().keySet());
        assertEquals("nothing else is left next to it", 1, mFile.getParentFile().list().length);
    }

    @Test
    public void aRecordCutOffAtTheEndIsDroppedAndTheNextOnesAreFine() throws IOException {
        mRecords.append(record("a", 1, 2, 3));
        mRecords.append(record("b", 4, 5, 6));
        byte[] whole = Files.readAllBytes(mFile.toPath());
        for (int cut = 1; cut < 9; cut++) {
            Files.write(mFile.toPath(), Arrays.copyOf(whole, whole.length - cut));
            assertEquals("cut " + cut, Collections.singleton("a"), mRecords.read().keySet());
            mRecords.append(record("c", 7));
            assertEquals(new HashSet<>(Arrays.asList("a", "c")), mRecords.read().keySet());
        }
    }

    @Test
    public void readingNeverChangesTheFile() throws IOException {
        // another process may be adding a record at this moment
        mRecords.append(record("a", 1, 2, 3));
        byte[] whole = Files.readAllBytes(mFile.toPath());
        byte[] part = Arrays.copyOf(whole, whole.length + 6);
        Files.write(mFile.toPath(), part);
        assertEquals(Collections.singleton("a"), mRecords.read().keySet());
        assertArrayEquals(part, Files.readAllBytes(mFile.toPath()));
    }

    @Test
    public void theRecordsAreInTheOrderTheyWereAdded() throws IOException {
        for (String key : new String[]{"d", "a", "c", "b", "a"}) mRecords.append(record(key, 1));
        assertEquals(Arrays.asList("d", "a", "c", "b"), new ArrayList<>(mRecords.read().keySet()));
    }

    @Test
    public void aFileOfSomethingElseIsEmptyAndCanBeWrittenTo() throws IOException {
        mRecords.append(record("a", 1));
        Files.write(mFile.toPath(), "something else".getBytes());
        assertTrue(mRecords.read().isEmpty());
        mRecords.append(record("a", 1));
        assertEquals(Collections.singleton("a"), mRecords.read().keySet());
    }
}
