/*
 * SPDX-FileCopyrightText: Copyright (c) 2021-2026 Yegor Bugayenko
 * SPDX-License-Identifier: MIT
 */
package com.yegor256.tojos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * In memory {@link Mono}.
 *
 * <p>The class is thread-safe.</p>
 *
 * @since 0.12.0
 */
public final class MnMemory implements Mono {

    /**
     * The list of rows.
     */
    private final AtomicReference<List<Map<String, String>>> mem;

    /**
     * Ctor.
     */
    public MnMemory() {
        this.mem = new AtomicReference<>(new ArrayList<>(0));
    }

    @Override
    public Collection<Map<String, String>> read() {
        return new ArrayList<>(this.mem.get());
    }

    @Override
    public void write(final Collection<Map<String, String>> rows) {
        this.mem.set(new ArrayList<>(rows));
    }

    @Override
    public void close() {
        // nothing to close here
    }
}
