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

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * A file of bytes by key, to keep what takes long to work out. Records are added at its end; the last one
 * of a key counts. What was cut off, by the end of the process, is dropped.
 */
final class RecordFile {

    private static final int FORMAT = 0x4e4f5601;

    private final File mFile;

    RecordFile(File file) {
        mFile = file;
    }

    /** @return the last record of each key, none if there is no such file */
    Map<String, byte[]> read() throws IOException {
        Map<String, byte[]> records = new HashMap<>();
        if (!mFile.exists()) return records;
        ByteBuffer file = ByteBuffer.wrap(readAll());
        int end = 0;
        if (file.remaining() >= 4 && file.getInt() == FORMAT) {
            end = file.position();
            while (file.remaining() >= 4) {
                int keyLength = file.getInt();
                if (keyLength < 0 || file.remaining() < keyLength + 4) break;
                byte[] key = new byte[keyLength];
                file.get(key);
                int length = file.getInt();
                if (length < 0 || file.remaining() < length) break;
                byte[] record = new byte[length];
                file.get(record);
                records.put(new String(key, StandardCharsets.UTF_8), record);
                end = file.position();
            }
        }
        if (end < file.capacity()) cut(end);
        return records;
    }

    private byte[] readAll() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) mFile.length());
        try (FileInputStream in = new FileInputStream(mFile)) {
            byte[] buffer = new byte[1 << 16];
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) bytes.write(buffer, 0, read);
        }
        return bytes.toByteArray();
    }

    private void cut(int end) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(mFile, "rw")) {
            file.setLength(end);
        }
    }

    /** Adds records, to a file that was read first if it was there. */
    void append(Map<String, byte[]> records) throws IOException {
        write(mFile, true, records);
    }

    /** Replaces the whole file by these records. */
    void write(Map<String, byte[]> records) throws IOException {
        File written = new File(mFile.getPath() + ".new");
        write(written, false, records);
        if (!written.renameTo(mFile)) throw new IOException("not renamed: " + written);
    }

    private static void write(File file, boolean append, Map<String, byte[]> records) throws IOException {
        File folder = file.getParentFile();
        if (folder != null && !folder.isDirectory() && !folder.mkdirs()) throw new IOException("no folder " + folder);
        boolean isNew = !append || file.length() == 0;
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file, append)))) {
            if (isNew) out.writeInt(FORMAT);
            for (Map.Entry<String, byte[]> record : records.entrySet()) {
                byte[] key = record.getKey().getBytes(StandardCharsets.UTF_8);
                out.writeInt(key.length);
                out.write(key);
                out.writeInt(record.getValue().length);
                out.write(record.getValue());
            }
        }
    }
}
