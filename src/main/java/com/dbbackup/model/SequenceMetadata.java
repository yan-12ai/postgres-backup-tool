package com.dbbackup.model;

import java.util.Objects;

/**
 * Immutable sequence definition plus its current position, so a restore
 * continues numbering exactly where the source database left off.
 */
public final class SequenceMetadata {

    private final String name;
    private final String dataType;
    private final long startValue;
    private final long minValue;
    private final long maxValue;
    private final long increment;
    private final boolean cycle;
    private final long lastValue;
    private final boolean called;

    public SequenceMetadata(String name, String dataType, long startValue, long minValue,
                            long maxValue, long increment, boolean cycle,
                            long lastValue, boolean called) {
        this.name = Objects.requireNonNull(name);
        this.dataType = dataType == null ? "bigint" : dataType;
        this.startValue = startValue;
        this.minValue = minValue;
        this.maxValue = maxValue;
        this.increment = increment;
        this.cycle = cycle;
        this.lastValue = lastValue;
        this.called = called;
    }

    public String getName() { return name; }
    public String getDataType() { return dataType; }
    public long getStartValue() { return startValue; }
    public long getMinValue() { return minValue; }
    public long getMaxValue() { return maxValue; }
    public long getIncrement() { return increment; }
    public boolean isCycle() { return cycle; }
    public long getLastValue() { return lastValue; }
    public boolean isCalled() { return called; }

    @Override
    public String toString() {
        return "Sequence{" + name + ", last=" + lastValue + (called ? "" : " (unused)") + "}";
    }
}
