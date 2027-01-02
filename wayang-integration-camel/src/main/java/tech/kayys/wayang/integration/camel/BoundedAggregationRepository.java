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
import org.apache.camel.spi.AggregationRepository;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Deployment-scoped, in-memory aggregation store with a hard active-group bound.
 *
 * <p>This repository deliberately does not implement recovery or optimistic locking.
 * Camel's aggregate processor serializes updates for a correlation key; repository
 * operations are synchronized so the configured group limit cannot be exceeded.</p>
 */
final class BoundedAggregationRepository implements AggregationRepository {
    private final int maximumGroups;
    private final Map<String, Exchange> groups = new HashMap<>();

    BoundedAggregationRepository(int maximumGroups) {
        if (maximumGroups < 1) {
            throw new IllegalArgumentException("maximumGroups must be positive");
        }
        this.maximumGroups = maximumGroups;
    }

    @Override
    public synchronized Exchange add(CamelContext camelContext, String key, Exchange exchange) {
        if (!groups.containsKey(key) && groups.size() >= maximumGroups) {
            throw new IllegalStateException("Aggregator exceeded its maximum active correlation groups");
        }
        return groups.put(key, exchange);
    }

    @Override
    public synchronized Exchange get(CamelContext camelContext, String key) {
        return groups.get(key);
    }

    @Override
    public synchronized void remove(CamelContext camelContext, String key, Exchange exchange) {
        groups.remove(key);
    }

    @Override
    public void confirm(CamelContext camelContext, String exchangeId) {
        // In-memory execution has no durable completion record to confirm.
    }

    @Override
    public synchronized Set<String> getKeys() {
        return Set.copyOf(groups.keySet());
    }

    synchronized void clear() {
        groups.clear();
    }
}
