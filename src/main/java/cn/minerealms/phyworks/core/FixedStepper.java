package cn.minerealms.phyworks.core;

/** Caps catch-up work while preserving the fractional step remainder. */
public final class FixedStepper {
    private double step;
    private int maxSteps;
    private double accumulated;
    private double dropped;
    private long steps;

    public FixedStepper(double step, int maxSteps) {
        configure(step,maxSteps);
    }

    public void configure(double step,int maxSteps) {
        if (!Double.isFinite(step) || step <= 0 || maxSteps < 1) throw new IllegalArgumentException();
        this.step = step;
        this.maxSteps = maxSteps;
    }

    public int advance(double elapsed, Runnable simulate) {
        if (!Double.isFinite(elapsed) || elapsed < 0 || elapsed > 3600) {
            throw new IllegalArgumentException("Elapsed seconds must be finite and in [0, 3600]");
        }
        accumulated += elapsed;
        int count = 0;
        while (count < maxSteps && accumulated + step * 1e-9 >= step) {
            simulate.run();
            accumulated = Math.max(0, accumulated - step);
            steps++;
            count++;
        }
        if (accumulated >= step) {
            double remainder = accumulated % step;
            dropped += accumulated - remainder;
            accumulated = remainder;
        }
        return count;
    }

    public long steps() { return steps; }
    public double droppedSeconds() { return dropped; }
}
