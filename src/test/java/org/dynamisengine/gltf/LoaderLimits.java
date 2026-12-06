package org.dynamisengine.gltf;

import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import org.junit.jupiter.api.function.Executable;

import static org.junit.jupiter.api.Assertions.*;

final class LoaderLimits {
    private LoaderLimits() {}

    static void rejectsPromptly(int inputBytes, String message, Executable check) {
        assertTimeoutPreemptively(Duration.ofSeconds(3), () -> {
            var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
            boolean measure = bean != null && bean.isThreadAllocatedMemoryEnabled();
            long before = measure ? bean.getCurrentThreadAllocatedBytes() : 0;
            var failure = assertThrows(IOException.class, check);
            long bytes = measure ? bean.getCurrentThreadAllocatedBytes() - before : 0;
            assertTrue(failure.getMessage().contains(message), failure::getMessage);
            if (measure) {
                assertTrue(bytes < (1L << 20) + inputBytes, "allocated " + bytes);
                System.out.println("Rejected " + message + " after allocating " + bytes + " bytes");
            }
        });
    }
}
