package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

public class SpeakerRelationshipTest {

    private NannyData makeData(UUID owner, List<UUID> littles) {
        NannyData d = new NannyData();
        d.setOwnerUUID(owner);
        d.setLittles(littles);
        return d;
    }

    @Test
    public void ownerUuidReturnsOwner() {
        UUID owner = UUID.randomUUID();
        NannyData d = makeData(owner, new ArrayList<>());
        assertEquals(SpeakerRelationship.OWNER, d.relationshipOf(owner));
    }

    @Test
    public void littleUuidReturnsLittle() {
        UUID owner = UUID.randomUUID();
        UUID little = UUID.randomUUID();
        List<UUID> littles = new ArrayList<>();
        littles.add(little);
        NannyData d = makeData(owner, littles);
        assertEquals(SpeakerRelationship.LITTLE, d.relationshipOf(little));
    }

    @Test
    public void unrelatedUuidReturnsVisitor() {
        UUID owner = UUID.randomUUID();
        UUID little = UUID.randomUUID();
        List<UUID> littles = new ArrayList<>();
        littles.add(little);
        NannyData d = makeData(owner, littles);
        assertEquals(SpeakerRelationship.VISITOR, d.relationshipOf(UUID.randomUUID()));
    }

    @Test
    public void nullSpeakerReturnsVisitor() {
        NannyData d = makeData(UUID.randomUUID(), new ArrayList<>());
        assertEquals(SpeakerRelationship.VISITOR, d.relationshipOf(null));
    }

    @Test
    public void nullLittlesListTreatedAsEmpty() {
        UUID owner = UUID.randomUUID();
        NannyData d = new NannyData();
        d.setOwnerUUID(owner);
        // Do not call setLittles — leaves the field at its default.
        assertEquals(SpeakerRelationship.OWNER, d.relationshipOf(owner));
        assertEquals(SpeakerRelationship.VISITOR, d.relationshipOf(UUID.randomUUID()));
    }
}
