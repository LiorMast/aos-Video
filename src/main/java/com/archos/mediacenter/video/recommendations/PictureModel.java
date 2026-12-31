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
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;

import org.tensorflow.lite.Interpreter;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.channels.FileChannel;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Tells what a picture shows, unlike PictureEdges, which only tells where its lines are: a small neural network
 * that learned it from pictures and their captions (TinyCLIP, see script/convert_picture_model.py). It works on
 * the device, without network. Several threads can use it.
 */
final class PictureModel implements AutoCloseable {

    static final int LENGTH = 256;

    private static final String FILE = "picture_model.tflite";
    // the pictures it looks at are that wide and high, whatever shape they had
    static final int SIZE = 224;
    private static final int COLORS = 3;
    // its values are between -0.4 and 0.4
    private static final float SCALE = 256;

    private final ByteBuffer mModel;
    // each one is used by one thread at a time
    private final Queue<Interpreter> mIdle = new ConcurrentLinkedQueue<>();

    /** @throws IOException also if it doesn't work on this device */
    PictureModel(Context context) throws IOException {
        try (AssetFileDescriptor file = context.getAssets().openFd(FILE);
             FileInputStream in = new FileInputStream(file.getFileDescriptor())) {
            mModel = in.getChannel().map(FileChannel.MapMode.READ_ONLY, file.getStartOffset(), file.getLength());
        }
        try {
            mIdle.add(open());
        } catch (LinkageError | RuntimeException e) {
            throw new IOException(e);
        }
    }

    private Interpreter open() {
        // more threads for one picture make it no faster
        return new Interpreter(mModel, new Interpreter.Options().setNumThreads(1).setUseXNNPACK(true));
    }

    /** @return what the pictures of the videos show, in a file of that folder */
    static SavedScreenshots saved(File folder) {
        return new SavedScreenshots(folder, "seen", LENGTH);
    }

    /**
     * @param bitmap recycled then
     * @return LENGTH values: two pictures that show about the same have about the same ones
     */
    byte[] see(Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        bitmap.recycle();
        ByteBuffer input = ByteBuffer.allocateDirect(SIZE * SIZE * COLORS * Float.BYTES).order(ByteOrder.nativeOrder());
        input.asFloatBuffer().put(shrink(pixels, width, height));
        float[][] output = new float[1][LENGTH];
        Interpreter interpreter = mIdle.poll();
        if (interpreter == null) interpreter = open();
        interpreter.run(input, output);
        mIdle.add(interpreter);
        return toBytes(output[0]);
    }

    /** @return the red, green and blue of each point of the picture, SIZE x SIZE of them, each from 0 to 255 */
    static float[] shrink(int[] pixels, int width, int height) {
        float[] colors = new float[SIZE * SIZE * COLORS];
        FloatBuffer to = FloatBuffer.wrap(colors);
        for (int y = 0; y < SIZE; y++) {
            int top = y * height / SIZE;
            int bottom = Math.max(top + 1, (y + 1) * height / SIZE);
            for (int x = 0; x < SIZE; x++) {
                int left = x * width / SIZE;
                int right = Math.max(left + 1, (x + 1) * width / SIZE);
                int red = 0;
                int green = 0;
                int blue = 0;
                for (int row = top; row < bottom; row++) {
                    for (int column = left; column < right; column++) {
                        int pixel = pixels[row * width + column];
                        red += pixel >> 16 & 0xff;
                        green += pixel >> 8 & 0xff;
                        blue += pixel & 0xff;
                    }
                }
                float count = (bottom - top) * (right - left);
                to.put(red / count).put(green / count).put(blue / count);
            }
        }
        return colors;
    }

    /** @return each value in a byte, 128 for 0 */
    static byte[] toBytes(float[] values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) Math.max(0, Math.min(255, Math.round(128 + SCALE * values[i])));
        return bytes;
    }

    /** Once no thread uses it any more. */
    @Override
    public void close() {
        for (Interpreter interpreter = mIdle.poll(); interpreter != null; interpreter = mIdle.poll()) interpreter.close();
    }
}
