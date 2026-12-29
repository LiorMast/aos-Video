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

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;

/**
 * What a thumbnail or screenshot looks like, in few bytes: how strong its edges are in each of 8 directions, in each of
 * 4 x 3 cells.
 */
final class PictureEdges {

    private static final int DIRECTIONS = 8;
    private static final int COLUMNS = 4;
    private static final int ROWS = 3;
    static final int LENGTH = DIRECTIONS * COLUMNS * ROWS;

    // the picture is made that small first
    private static final int WIDTH = 33;
    private static final int HEIGHT = 21;
    // from that many points of the original, across and down, each one of the small picture
    private static final int POINTS = 16;
    // the strongest edges possible in a cell stay below 256
    private static final double SCALE = 1.75;
    // how much the brightness (0 to 255) changes from one point of a blank picture to the next, at most
    private static final double BLANK_STEP = 1;

    private PictureEdges() {
    }

    /** @return the edges of the picture in that file, or null if there is none */
    static byte[] read(File file) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        // smaller is faster to decode; twice the size needed is enough
        while (options.outWidth / (2 * options.inSampleSize) >= 2 * WIDTH
                && options.outHeight / (2 * options.inSampleSize) >= 2 * HEIGHT) options.inSampleSize *= 2;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
        return bitmap == null ? null : of(bitmap);
    }

    /** @param bitmap recycled then */
    static byte[] of(Bitmap bitmap) {
        // every pixel of a thumbnail; every third row and column of a full HD frame tell as much as all
        int step = Math.max(1, Math.min(bitmap.getWidth() / (WIDTH * POINTS), bitmap.getHeight() / (HEIGHT * POINTS)));
        int width = bitmap.getWidth() / step;
        int height = bitmap.getHeight() / step;
        int[] pixels = new int[width * height];
        int[] row = new int[bitmap.getWidth()];
        for (int y = 0; y < height; y++) {
            bitmap.getPixels(row, 0, row.length, 0, y * step, row.length, 1);
            for (int x = 0; x < width; x++) pixels[y * width + x] = row[x * step];
        }
        bitmap.recycle();
        return of(pixels, width, height);
    }

    /** @param pixels as Bitmap.getPixels gives them */
    static byte[] of(int[] pixels, int width, int height) {
        float[] gray = shrink(pixels, width, height);
        double[] sums = new double[LENGTH];
        for (int y = 0; y < HEIGHT - 1; y++) {
            for (int x = 0; x < WIDTH - 1; x++) {
                float across = gray[y * WIDTH + x + 1] - gray[y * WIDTH + x];
                float down = gray[(y + 1) * WIDTH + x] - gray[y * WIDTH + x];
                double turn = (Math.atan2(down, across) + Math.PI) / (2 * Math.PI); // from 0 to 1
                int cell = y * ROWS / (HEIGHT - 1) * COLUMNS + x * COLUMNS / (WIDTH - 1);
                sums[cell * DIRECTIONS + (int) (turn * (DIRECTIONS - 0.001))] += Math.hypot(across, down);
            }
        }
        byte[] edges = new byte[LENGTH];
        for (int i = 0; i < LENGTH; i++) edges[i] = (byte) Math.round(SCALE * Math.sqrt(sums[i]));
        return edges;
    }

    /**
     * @param edges of one or several pictures
     * @param from where the ones of the picture start
     * @return whether there is next to nothing on the picture, as when a video fades in or out
     */
    static boolean isBlank(byte[] edges, int from) {
        int squares = 0;
        for (int i = from; i < from + LENGTH; i++) squares += (edges[i] & 0xff) * (edges[i] & 0xff);
        return squares < SCALE * SCALE * BLANK_STEP * (WIDTH - 1) * (HEIGHT - 1);
    }

    /** @return how bright each part of the picture is, WIDTH x HEIGHT of them */
    private static float[] shrink(int[] pixels, int width, int height) {
        float[] gray = new float[WIDTH * HEIGHT];
        for (int y = 0; y < HEIGHT; y++) {
            int top = y * height / HEIGHT;
            int bottom = Math.max(top + 1, (y + 1) * height / HEIGHT);
            for (int x = 0; x < WIDTH; x++) {
                int left = x * width / WIDTH;
                int right = Math.max(left + 1, (x + 1) * width / WIDTH);
                long sum = 0;
                for (int row = top; row < bottom; row++)
                    for (int column = left; column < right; column++) sum += brightness(pixels[row * width + column]);
                gray[y * WIDTH + x] = sum / 1000f / ((bottom - top) * (right - left));
            }
        }
        return gray;
    }

    // in thousandths, from 0 to 255000
    private static int brightness(int pixel) {
        return 299 * (pixel >> 16 & 0xff) + 587 * (pixel >> 8 & 0xff) + 114 * (pixel & 0xff);
    }
}
