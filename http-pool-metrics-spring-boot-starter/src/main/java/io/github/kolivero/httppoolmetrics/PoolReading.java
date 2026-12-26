package io.github.kolivero.httppoolmetrics;

import java.util.Map;

/**
 * One pool at one moment.
 *
 * @param targets the numbers for each target the pool has a route to
 * @param totalLeased connections in use in the whole pool
 * @param totalMax the limit for the whole pool
 */
record PoolReading(Map<String, PoolSample> targets, int totalLeased, int totalMax) {}
