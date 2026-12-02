package cn.minerealms.phyworks;

import cn.minerealms.phyworks.core.FixedStepper;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class FixedStepperTest {
    @Test void capsCatchupAndPreservesRemainder() {
        FixedStepper stepper = new FixedStepper(0.01, 4);
        AtomicInteger calls = new AtomicInteger();
        assertEquals(4, stepper.advance(0.107, calls::incrementAndGet));
        assertEquals(0.06, stepper.droppedSeconds(), 1e-9);
        assertEquals(1, stepper.advance(0.003, calls::incrementAndGet));
        assertEquals(5, stepper.steps());
        assertEquals(5, calls.get());
    }

    @Test void rejectsInvalidTimeAndKeepsZeroWorkIdle() {
        FixedStepper stepper = new FixedStepper(1.0 / 60, 4);
        assertThrows(IllegalArgumentException.class, () -> stepper.advance(Double.NaN, () -> fail()));
        assertThrows(IllegalArgumentException.class, () -> stepper.advance(-1, () -> fail()));
        assertEquals(0, stepper.advance(0, () -> fail()));
    }
}
