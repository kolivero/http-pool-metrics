package io.github.kolivero.httppoolmetrics;

/**
 * The state of the connections to one target.
 *
 * @param leased connections in use
 * @param pending requests waiting for a connection
 * @param max the per-route limit
 */
record PoolSample(int leased, int pending, int max) {

  PoolSample plus(PoolSample other) {
    return new PoolSample(leased + other.leased, pending + other.pending, max + other.max);
  }
}
