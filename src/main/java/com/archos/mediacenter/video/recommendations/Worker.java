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

import android.os.Handler;
import android.os.Looper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Works things out in the background, one after the other, and gives them on the main thread. */
final class Worker {

    private static final Logger log = LoggerFactory.getLogger(Worker.class);

    private final ExecutorService mThread;
    private final Handler mMainThread = new Handler(Looper.getMainLooper());

    /** @param priority of its thread (Thread.setPriority) */
    Worker(int priority) {
        mThread = Executors.newSingleThreadExecutor(work -> {
            Thread thread = new Thread(work, "Worker");
            thread.setPriority(priority);
            return thread;
        });
    }

    void execute(Runnable work) {
        mThread.execute(work);
    }

    /** Does the work once the main thread, to call this on, has nothing left to do. */
    void executeWhenIdle(Runnable work) {
        Looper.myQueue().addIdleHandler(() -> {
            mThread.execute(work);
            return false;
        });
    }

    /**
     * @param otherwise what to give if the work fails, e.g. a database closed under it by the import of a library
     * @param done gets what was worked out, unless cancelled
     * @return what cancels it
     */
    <T> Runnable load(Supplier<T> work, T otherwise, Consumer<T> done) {
        AtomicBoolean cancelled = new AtomicBoolean();
        mThread.execute(() -> {
            if (cancelled.get()) return;
            T result = otherwise;
            try {
                result = work.get();
            } catch (RuntimeException e) {
                log.warn("load: nothing worked out", e);
            }
            T given = result;
            mMainThread.post(() -> {
                if (!cancelled.get()) done.accept(given);
            });
        });
        return () -> cancelled.set(true);
    }
}
