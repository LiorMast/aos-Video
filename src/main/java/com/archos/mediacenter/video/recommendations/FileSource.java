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

import android.content.Context;
import android.net.Uri;

import com.archos.filecorelibrary.FileEditor;
import com.archos.filecorelibrary.FileUtils;
import com.archos.filecorelibrary.MetaFile2;
import com.archos.mediacenter.filecoreextension.upnp2.MetaFileFactoryWithUpnp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * A file to read here and there, on the network too. Going forward skips what is between, which costs
 * nothing on most servers; only going back opens the file again.
 */
final class FileSource implements Closeable {

    private static final Logger log = LoggerFactory.getLogger(FileSource.class);

    final long size;
    private final FileEditor mFile;
    private InputStream mStream;
    private long mPosition;

    FileSource(FileEditor file, long size) {
        mFile = file;
        this.size = size;
    }

    /**
     * Opens the file.
     * @param path as the media library writes it
     */
    static FileSource open(Context context, String path) throws IOException {
        Uri uri = Uri.parse(path);
        try {
            MetaFile2 file = MetaFileFactoryWithUpnp.getMetaFileForUrl(FileUtils.isLocal(uri) ? Uri.fromFile(new File(path)) : uri);
            FileSource source = new FileSource(file.getFileEditorInstance(context), file.length());
            source.openAt(0);
            return source;
        } catch (Exception e) { // whatever the protocol throws
            throw new IOException(e);
        }
    }

    private void openAt(long position) throws IOException {
        close();
        try {
            mStream = mFile.getInputStream(position);
        } catch (Exception e) {
            throw new IOException(e);
        }
        if (mStream == null) throw new IOException("not opened");
        mPosition = position;
    }

    /** Called by soundbands.c. @return how many bytes were read, at most count, -1 at the end */
    int readAt(long position, byte[] buffer, int count) throws IOException {
        if (mStream == null || position < mPosition) openAt(position);
        while (mPosition < position) {
            long skipped = mStream.skip(position - mPosition);
            if (skipped <= 0) throw new EOFException("nothing to skip at " + mPosition);
            mPosition += skipped;
        }
        int read = mStream.read(buffer, 0, count);
        if (read > 0) mPosition += read;
        return read;
    }

    @Override
    public void close() {
        if (mStream == null) return;
        try {
            mStream.close();
        } catch (IOException e) { // what was read is there
            log.warn("close", e);
        }
        mStream = null;
    }
}
