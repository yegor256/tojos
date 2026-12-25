/*
 * SPDX-FileCopyrightText: Copyright (c) 2021-2026 Yegor Bugayenko
 * SPDX-License-Identifier: MIT
 */
package com.yegor256.tojos;

import com.yegor256.Mktmp;
import com.yegor256.MktmpResolver;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.cactoos.Scalar;
import org.cactoos.experimental.Threads;
import org.cactoos.number.SumOf;
import org.hamcrest.MatcherAssert;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Test case for {@link MnSticky}.
 *
 * @since 0.12.0
 */
@ExtendWith(MktmpResolver.class)
final class MnStickyTest {

    @Test
    void readsFromEmpty() {
        MatcherAssert.assertThat(
            "must work fine",
            new MnSticky(new MnMemory()).read().size(),
            Matchers.equalTo(0)
        );
    }

    @Test
    void checksSimpleScenario(@Mktmp final Path temp) {
        final Mono sticky = new MnSticky(new MnCsv(temp.resolve("x.csv")));
        final Map<String, String> row = new HashMap<>(0);
        final String key = Tojos.ID_KEY;
        final String value = "привет,\t\012 \"друг\"!";
        row.put(key, value);
        final Collection<Map<String, String>> rows = new ArrayList<>(0);
        rows.add(row);
        sticky.write(rows);
        MatcherAssert.assertThat(
            "must work fine",
            sticky.read().iterator().next().get(key),
            Matchers.equalTo(value)
        );
    }

    @Test
    void retriesReadAfterItFailed() {
        final Mono stored = new MnMemory();
        new TjDefault(stored).add("alice");
        final Mono sticky = new MnSticky(new MnStickyTest.MnBrokenOnce(stored));
        Assertions.assertThrows(
            UncheckedIOException.class,
            sticky::read,
            "must report the first failed read"
        );
        MatcherAssert.assertThat(
            "must read the origin again after the first read failed",
            MnStickyTest.ids(sticky),
            Matchers.contains("alice")
        );
    }

    @Test
    void keepsStoredRowsWhenFirstReadFails() {
        final Mono stored = new MnMemory();
        new TjDefault(stored).add("bob");
        final Mono sticky = new MnSticky(new MnStickyTest.MnBrokenOnce(stored));
        Assertions.assertThrows(
            UncheckedIOException.class,
            sticky::read,
            "must report the failed read"
        );
        new TjDefault(sticky).add("carol");
        MatcherAssert.assertThat(
            "must not erase the stored rows when a row is added after a failed read",
            MnStickyTest.ids(stored),
            Matchers.contains("bob", "carol")
        );
    }

    @Test
    void readsAndWritesConcurrentlyWithHighFrequency(@Mktmp final Path temp) {
        final int processors = Runtime.getRuntime().availableProcessors();
        MatcherAssert.assertThat(
            "must work fine",
            new SumOf(
                new Threads<>(
                    processors,
                    MnStickyTest.tasks(
                        new TjDefault(
                            new MnSticky(new MnJson(temp.resolve("x.json")))
                        ),
                        processors
                    )
                )
            ),
            Matchers.equalTo(processors)
        );
    }

    private static List<String> ids(final Mono mono) {
        return mono.read().stream()
            .map(row -> row.get(Tojos.ID_KEY))
            .collect(Collectors.toList());
    }

    private static List<Scalar<Integer>> tasks(final Tojos tojos, final int count) {
        return IntStream.range(0, count)
            .mapToObj(String::valueOf)
            .map(tojos::add)
            .map(MnStickyTest::toTask)
            .collect(Collectors.toList());
    }

    private static Scalar<Integer> toTask(final Tojo tojo) {
        return () -> {
            final String key = "uuid";
            final String uuid = UUID.randomUUID().toString();
            tojo.set(key, uuid);
            tojo.get(key);
            tojo.set(key, uuid);
            tojo.get(key);
            tojo.set(key, uuid);
            tojo.get(key);
            return 1;
        };
    }

    /**
     * Mono that fails on the first read and works after that.
     *
     * @since 0.20.2
     */
    private static final class MnBrokenOnce implements Mono {

        /**
         * Original Mono.
         */
        private final Mono origin;

        /**
         * Must the next read fail?
         */
        private final AtomicBoolean broken;

        /**
         * Ctor.
         *
         * @param mono The original one
         */
        MnBrokenOnce(final Mono mono) {
            this.origin = mono;
            this.broken = new AtomicBoolean(true);
        }

        @Override
        public Collection<Map<String, String>> read() {
            if (this.broken.getAndSet(false)) {
                throw new UncheckedIOException(new IOException("read failed"));
            }
            return this.origin.read();
        }

        @Override
        public void write(final Collection<Map<String, String>> rows) {
            this.origin.write(rows);
        }

        @Override
        public void close() throws IOException {
            this.origin.close();
        }
    }
}
