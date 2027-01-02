/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package tech.kayys.wayang.integration.camel;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.spi.OptimisticLockingAggregationRepository;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Deployment-scoped, in-memory aggregation store with a hard active-group bound.
 *
 * <p>Optimistic compare-and-set updates prevent concurrent exchanges for the same
 * correlation key from silently overwriting one another. This repository deliberately
 * does not implement durable recovery.</p>
 */
final class BoundedAggregationRepository implements OptimisticLockingAggregationRepository {
    private final int maximumGroups;
    private final ConcurrentMap<String, Exchange> groups = new ConcurrentHashMap<>();
    private final AtomicInteger activeGroups = new AtomicInteger();

    BoundedAggregationRepository(int maximumGroups) {
        if (maximumGroups < 1) {
            throw new IllegalArgumentException("maximumGroups must be positive");
        }
        this.maximumGroups = maximumGroups;
    }

    @Override
    public Exchange add(CamelContext camelContext, String key, Exchange exchange) {
        final Exchange[] previous = new Exchange[1];
        groups.compute(key, (ignored, current) -> {
            if (current == null) reserveGroup();
            previous[0] = current;
            return exchange;
        });
        return previous[0];
    }

    @Override
    public Exchange add(CamelContext camelContext, String key, Exchange oldExchange, Exchange newExchange) {
        final Exchange[] previous = new Exchange[1];
        groups.compute(key, (ignored, current) -> {
            if (current != oldExchange) {
                throw new OptimisticLockingException();
            }
            if (current == null) reserveGroup();
            previous[0] = current;
            return newExchange;
        });
        return previous[0];
    }

    private void reserveGroup() {
        int count = activeGroups.incrementAndGet();
        if (count > maximumGroups) {
            activeGroups.decrementAndGet();
            throw new IllegalStateException("Aggregator exceeded its maximum active correlation groups");
        }
    }

    @Override
    public Exchange get(CamelContext camelContext, String key) {
        return groups.get(key);
    }

    @Override
    public void remove(CamelContext camelContext, String key, Exchange exchange) {
        groups.compute(key, (ignored, current) -> {
            if (current != exchange) throw new OptimisticLockingException();
            activeGroups.decrementAndGet();
            return null;
        });
    }

    @Override
    public void confirm(CamelContext camelContext, String exchangeId) {
        // In-memory execution has no durable completion record to confirm.
    }

    @Override
    public Set<String> getKeys() {
        return Set.copyOf(groups.keySet());
    }

    void clear() {
        groups.clear();
        activeGroups.set(0);
    }
}
