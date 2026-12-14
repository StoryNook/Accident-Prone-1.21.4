package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NannyManagerIndexTest {

    @Test
    void sameNannyIsIndexedOnlyOncePerLittle() {
        Map<UUID, List<UUID>> index = new HashMap<>();
        UUID little = UUID.randomUUID();
        UUID nanny = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        // The owner is also one of her own littles, so the rebuild adds the pair twice.
        NannyManager.addToIndex(index, little, nanny);
        NannyManager.addToIndex(index, little, nanny);
        NannyManager.addToIndex(index, little, other);
        assertEquals(List.of(nanny, other), index.get(little));
    }

    @Test
    void distinctKeepsOrderAndDropsRepeats() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        List<UUID> in = new ArrayList<>(List.of(a, b, a, b, a));
        assertEquals(List.of(a, b), NannyManager.distinct(in));
    }
}
