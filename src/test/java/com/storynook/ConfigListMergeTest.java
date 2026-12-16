package com.storynook;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class ConfigListMergeTest {
    @Test
    void onlyNewNeverOfferedLinesAreAdded() {
        assertEquals(List.of("c"), ConfigListMerge.additions(List.of("a"), List.of("a", "b", "c"), Set.of("b")));
        assertEquals(List.of(), ConfigListMerge.additions(List.of("a", "b"), List.of("a", "b"), Set.of()));
    }

    @Test
    void anUpdateAddsLinesOnceAndADeletedLineStaysDeleted() throws Exception {
        File offered = Files.createTempFile("offered", ".txt").toFile();
        offered.delete();
        YamlConfiguration server = new YamlConfiguration();
        server.set("idle.CARING", List.of("one", "two"));
        YamlConfiguration v1 = new YamlConfiguration();
        v1.set("idle.CARING", List.of("one", "two"));
        assertEquals(0, ConfigListMerge.apply(server, v1, offered));

        // the update brings "three"; the owner's own line stays
        server.set("idle.CARING", List.of("one", "two", "my own line"));
        YamlConfiguration v2 = new YamlConfiguration();
        v2.set("idle.CARING", List.of("one", "two", "three"));
        v2.set("idle.STRICT", List.of("new mood"));
        assertEquals(1, ConfigListMerge.apply(server, v2, offered));
        assertEquals(List.of("one", "two", "my own line", "three"), server.getStringList("idle.CARING"));

        // the owner deletes "three"; the next start does not bring it back
        server.set("idle.CARING", List.of("one", "two", "my own line"));
        assertEquals(0, ConfigListMerge.apply(server, v2, offered));
        assertEquals(List.of("one", "two", "my own line"), server.getStringList("idle.CARING"));
        offered.delete();
    }
}
