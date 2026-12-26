package cn.kycraft.kuayue.spi;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModuleServiceTest {
    @Test
    void missingAndDuplicateProvidersAreNamedAndTheOriginalBindingIsRetained() {
        var service = new ModuleService<Runnable>("站场表示");
        assertTrue(assertThrows(IllegalStateException.class, service::require)
                .getMessage().contains("站场表示"));
        assertThrows(NullPointerException.class, () -> service.bind(null));
        Runnable original = () -> {};
        service.bind(original);
        assertTrue(assertThrows(IllegalStateException.class, () -> service.bind(() -> {}))
                .getMessage().contains("站场表示"));
        assertSame(original, service.require());
    }
}
