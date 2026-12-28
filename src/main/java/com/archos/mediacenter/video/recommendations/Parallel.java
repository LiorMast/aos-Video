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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;

/** Does something for many videos on several threads, which leave the processor to others when needed. */
final class Parallel {

    /** Told how many of them are done, from any thread. */
    interface Progress {
        void at(int done, int total);
    }

    private Parallel() {
    }

    static void forEach(int count, IntConsumer job) {
        forEach(count, job, (done, total) -> { });
    }

    /** Runs the job for each number from 0 to count - 1, and comes back once all are done. */
    static void forEach(int count, IntConsumer job, Progress progress) {
        progress.at(0, count);
        AtomicInteger next = new AtomicInteger();
        AtomicInteger done = new AtomicInteger();
        AtomicReference<RuntimeException> failure = new AtomicReference<>();
        Runnable work = () -> {
            try {
                for (int i = next.getAndIncrement(); i < count && failure.get() == null; i = next.getAndIncrement()) {
                    job.accept(i);
                    progress.at(done.incrementAndGet(), count);
                }
            } catch (RuntimeException e) {
                failure.compareAndSet(null, e);
            }
        };
        List<Thread> threads = new ArrayList<>();
        // two processors are left to the rest of the app
        for (int i = 0; i < Math.min(count, Math.max(1, Runtime.getRuntime().availableProcessors() - 2)); i++) {
            Thread thread = new Thread(work, "suggestions " + i);
            thread.setPriority(Thread.NORM_PRIORITY - 1); // a background thread for Android
            thread.start();
            threads.add(thread);
        }
        boolean interrupted = false;
        for (Thread thread : threads) {
            while (true) {
                try {
                    thread.join();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (failure.get() != null) throw failure.get();
    }
}
