/*
 * SPDX-FileCopyrightText: Copyright (c) 2021-2026 Yegor Bugayenko
 * SPDX-License-Identifier: MIT
 */
package com.yegor256.tojos;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * This decorator prevents immediate write to the disk.
 *
 * <p>You should use this one ONLY if you are sure that nobody else
 * is touching the file/mono. Otherwise, there will be synchronization
 * issues.</p>
 *
 * <p>The class is thread-safe.</p>
 *
 * @since 0.12.0
 */
public final class MnPostponed implements Mono {

    /**
     * Original Mono.
     */
    private final Mono origin;

    /**
     * Cached rows.
     */
    private final MnMemory mem;

    /**
     * Is it the first time?
     */
    private final AtomicBoolean first;

    /**
     * Pending writes. A flush claims the count before writing to the origin
     * and adds it back on failure.
     */
    private final AtomicLong dirty;

    /**
     * Lock for synchronization.
     */
    private final ReentrantLock lock;

    /**
     * Flushing thread. Closing interrupts it before waiting for the lock
     * and again afterwards in case the origin consumed the interrupt.
     */
    private final Thread flush;

    /**
     * Ctor.
     *
     * @param mono The original one
     */
    public MnPostponed(final Mono mono) {
        this(mono, 100L);
    }

    /**
     * Ctor.
     *
     * @param mono The original one
     * @param msec Delay between write operations, in milliseconds
     */
    public MnPostponed(final Mono mono, final long msec) {
        this.origin = mono;
        this.mem = new MnMemory();
        this.first = new AtomicBoolean(true);
        this.dirty = new AtomicLong();
        this.lock = new ReentrantLock();
        // @checkstyle ConstructorsCodeFreeCheck (1 line)
        this.flush = MnPostponed.start(mono, this.mem, msec, this.dirty, this.lock);
    }

    @Override
    public Collection<Map<String, String>> read() {
        this.lock.lock();
        try {
            if (this.first.get()) {
                this.mem.write(this.origin.read());
                this.first.set(false);
            }
            return this.mem.read();
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public void write(final Collection<Map<String, String>> rows) {
        this.lock.lock();
        try {
            this.mem.write(rows);
            this.first.set(false);
            this.dirty.incrementAndGet();
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public void close() {
        this.flush.interrupt();
        this.lock.lock();
        try {
            this.flush.interrupt();
            MnPostponed.save(this.origin, this.mem, this.dirty);
        } finally {
            this.lock.unlock();
        }
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private static void save(final Mono main, final Mono cache, final AtomicLong flag) {
        final long writes = flag.getAndSet(0L);
        if (writes != 0L) {
            try {
                main.write(cache.read());
            // @checkstyle IllegalCatchCheck (1 line)
            } catch (final Throwable failure) {
                flag.addAndGet(writes);
                throw failure;
            }
        }
    }

    private static Thread start(final Mono main, final Mono cache,
        final long msec, final AtomicLong flag, final ReentrantLock lck) {
        final Thread thread = new Thread(
            () -> {
                while (true) {
                    try {
                        Thread.sleep(msec);
                        lck.lockInterruptibly();
                    } catch (final InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    try {
                        MnPostponed.save(main, cache, flag);
                    } finally {
                        lck.unlock();
                    }
                }
            }
        );
        thread.setDaemon(false);
        thread.start();
        return thread;
    }
}
