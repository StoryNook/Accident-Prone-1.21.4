package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

class TaskPromiseGuardTest {
    @Test
    void concreteTasksAreRecognised() {
        assertTrue(TaskPromiseGuard.asksForTask("Nana, can you brew me some long lasting fire resistance potions?"));
        assertTrue(TaskPromiseGuard.asksForTask("make me a diamond sword"));
        assertTrue(TaskPromiseGuard.asksForTask("can you enchant my pickaxe"));
        assertTrue(TaskPromiseGuard.asksForTask("go find me some iron"));
        assertTrue(TaskPromiseGuard.asksForTask("build me a house please"));
    }

    @Test
    void feelingsAndCareAreNotTasks() {
        assertFalse(TaskPromiseGuard.asksForTask("always love me"));
        assertFalse(TaskPromiseGuard.asksForTask("work on being nicer"));
        assertFalse(TaskPromiseGuard.asksForTask("you make me so happy"));
        assertFalse(TaskPromiseGuard.asksForTask("please make me feel better"));
        assertFalse(TaskPromiseGuard.asksForTask("can you give me a hug"));
        assertFalse(TaskPromiseGuard.asksForTask("get me a drink please"));
        assertFalse(TaskPromiseGuard.asksForTask("can I get a change"));
        assertFalse(TaskPromiseGuard.asksForTask("I love you nana"));
        assertFalse(TaskPromiseGuard.asksForTask(null));
    }

    @Test
    void promisesAreRecognised() {
        assertTrue(TaskPromiseGuard.promisesTask("Of course, sweetie, I'll get started on those potions."));
        assertTrue(TaskPromiseGuard.promisesTask("I’ll work on it, little one."));
        assertTrue(TaskPromiseGuard.promisesTask("Coming right up!"));
        assertTrue(TaskPromiseGuard.promisesTask("Let me see what I can do."));
        assertTrue(TaskPromiseGuard.promisesTask("Give me a moment and they'll be ready."));
        assertFalse(TaskPromiseGuard.promisesTask("I don't know how to brew potions, sweetheart."));
        assertFalse(TaskPromiseGuard.promisesTask("That's beyond me, but I can make you diapers."));
        assertFalse(TaskPromiseGuard.promisesTask("I'll always love you, little one."));
    }

    @Test
    void onlyAnEmptyPromiseToATaskIsReplaced() {
        assertTrue(TaskPromiseGuard.shouldReplace("brew me a fire potion", "I'll get right on that, hun."));
        // honest refusal stays
        assertFalse(TaskPromiseGuard.shouldReplace("brew me a fire potion", "I don't know how to brew, hun."));
        // a subjective request keeps its warm answer, even one that sounds like a promise
        assertFalse(TaskPromiseGuard.shouldReplace("work on being nicer", "I'll try to be gentler with you."));
        assertFalse(TaskPromiseGuard.shouldReplace("always love me", "I will, always."));
    }

    @Test
    void honestLineAndPromptAreUsable() {
        assertTrue(TaskPromiseGuard.honestLine(new Random(1)).contains("{pet}"));
        String p = TaskPromiseGuard.promptSection(false);
        assertFalse(p.contains("bamboo farm"));
        assertTrue(TaskPromiseGuard.promptSection(true).contains("bamboo farm"));
        assertTrue(p.contains("point out ore"));
        assertTrue(p.contains("do NOT know how"));
        assertTrue(p.contains("always love me"));
    }
}
