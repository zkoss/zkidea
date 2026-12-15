package org.zkoss.zkpreview;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.zkoss.zkpreview.testutil.Variants;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code GET /<page>.zul?listeners=json} at the engine level, on three pinned ZK releases.
 *
 * <p>The fixture Composers and ViewModels ({@code src/listenerFixtures}) are not on this JVM's
 * classpath: each render gets them through its own classpath, where a project's compiled output
 * would be. That makes the scoped classloader the only route to them, so the
 * {@link ForbiddenLoadTracker} cases below prove the listing reads their class files without
 * loading a single one, and the static-initializer probe proves no class was initialized.
 */
class ListenerListingTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");
    private static final Path EXPECTED = FIXTURES.resolve("listeners");
    private static final String FIXTURE_PACKAGE = "com.example.zkpreview.listeners.";
    private static final String PROBE_PROPERTY = "zkpreview.listenerFixture.initialized";

    static Stream<Variants.Named> versions() {
        return Variants.pinnedReleases();
    }

    @ParameterizedTest(name = "isolated listing of every listener source [{0}]")
    @MethodSource("versions")
    void isolatedListingCoversEverySource(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            assertListingEquals("listeners.isolated.json", listing(engine, "/listeners/listeners.zul"));
        }
    }

    // Same reconstruction as isolated, plus what only running the composer shows: the listener
    // LegacyComposer adds in code replaces the isolated listing's undetermined entry (S7), and the
    // #sav warning is there although the real composer ran (spike mismatch M9).
    @ParameterizedTest(name = "controllers-on listing adds the code listener [{0}]")
    @MethodSource("versions")
    void controllersOnListingAddsTheCodeListener(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.of(true, 60))) {
            assertListingEquals("listeners.controllers.json", listing(engine, "/listeners/listeners.zul"));
        }
    }

    @ParameterizedTest(name = "neither a render nor a listing loads a controller class [{0}]")
    @MethodSource("versions")
    void listingLoadsNoControllerClass(Variants.Named version) throws Exception {
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(List.of(FIXTURE_PACKAGE));
        try (RenderEngine engine = engine(version, tracker, ControllerPolicy.fromProcessDefault())) {
            RenderResult page = engine.renderZul("/listeners/listeners.zul");
            assertTrue(page.isSuccess(), () -> describe(page));
            JsonObject listing = listing(engine, "/listeners/listeners.zul");

            assertEquals(List.of(), tracker.getAttempts());
            assertTrue(listing.toString().contains(FIXTURE_PACKAGE + "OrderComposer#doSave"),
                    () -> "handlers must still be resolved, from the class files: " + listing);
        }
    }

    // The control for the case above: the same tracker does record loads once controllers run, so
    // its empty list there is a measurement, not a tracker that never fires.
    @ParameterizedTest(name = "control: controllers on do load controller classes [{0}]")
    @MethodSource("versions")
    void trackerRecordsLoadsWhenControllersRun(Variants.Named version) throws Exception {
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(List.of(FIXTURE_PACKAGE));
        try (RenderEngine engine = engine(version, tracker, ControllerPolicy.of(true, 60))) {
            RenderResult r = engine.renderListeners("/listeners/listeners.zul", Map.of());
            assertEquals(ControllerOutcome.FAILED, r.getControllers(), () -> describe(r));
            assertTrue(tracker.getAttempts().contains(FIXTURE_PACKAGE + "OrderComposer"),
                    () -> "attempts: " + tracker.getAttempts());
        }
    }

    @ParameterizedTest(name = "no static initializer runs [{0}]")
    @MethodSource("versions")
    void listingRunsNoStaticInitializer(Variants.Named version) throws Exception {
        clearProbeProperties();
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            RenderResult page = engine.renderZul("/listeners/listeners-probe.zul");
            assertTrue(page.isSuccess(), () -> describe(page));
            JsonObject listing = listing(engine, "/listeners/listeners-probe.zul");

            assertNull(System.getProperty(PROBE_PROPERTY + ".ProbeComposer"));
            assertNull(System.getProperty(PROBE_PROPERTY + ".ProbeViewModel"));
            assertEquals(FIXTURE_PACKAGE + "ProbeComposer#go", handlerOf(listing, "/probeWin/probe"));
            assertEquals(FIXTURE_PACKAGE + "ProbeViewModel#probeCommand", handlerOf(listing, "/probeVmWin/probeCmd"));
        } finally {
            clearProbeProperties();
        }
    }

    // The probe's control: with controllers on, the same page does initialize both classes, so the
    // nulls above are a measurement and not a probe that can never fire.
    @ParameterizedTest(name = "control: controllers on do run the static initializers [{0}]")
    @MethodSource("versions")
    void staticInitializersRunWhenControllersRun(Variants.Named version) throws Exception {
        clearProbeProperties();
        try (RenderEngine engine = engine(version, null, ControllerPolicy.of(true, 60))) {
            RenderResult r = engine.renderListeners("/listeners/listeners-probe.zul", Map.of());

            assertEquals(ControllerOutcome.EXECUTED, r.getControllers(), () -> describe(r));
            assertEquals("true", System.getProperty(PROBE_PROPERTY + ".ProbeComposer"));
            assertEquals("true", System.getProperty(PROBE_PROPERTY + ".ProbeViewModel"));
        } finally {
            clearProbeProperties();
        }
    }

    // Reading bytes does not resolve a method signature, so a parameter type the classpath lacks
    // costs nothing; a class with no bytes at all, and values only a run could evaluate, are
    // listed as undetermined rather than silently dropped.
    @ParameterizedTest(name = "unreadable classes and values are undetermined, not silent [{0}]")
    @MethodSource("versions")
    void unreadableClassesAndValuesAreUndetermined(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject listing = listing(engine, "/listeners/listeners-unreadable.zul");

            assertEquals(FIXTURE_PACKAGE + "MissingTypeComposer#onClick$btn", handlerOf(listing, "/missingTypeWin/btn"));
            assertUndetermined(listing, "/neverCompiledArea", "classNotFound", FIXTURE_PACKAGE + "NeverCompiled");
            assertUndetermined(listing, "/exprVmWin/exprVmBtn", "nonLiteralViewModel", "vmFactory");
            assertUndetermined(listing, "/exprVmWin/exprCmdBtn", "nonLiteralCommand", "vm.next");
        }
    }

    // Each composer kind wires its own way (OTHER: not at all); @Listen clauses are split by ZK's
    // own parser, priorities dropped; onX$a$b ids are read right to left and a miss is skipped.
    @ParameterizedTest(name = "composer kinds and @Listen clause forms [{0}]")
    @MethodSource("versions")
    void composerKindsAndClauseForms(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject listing = listing(engine, "/listeners/listeners-kinds.zul");

            assertEquals(List.of("onOpen " + FIXTURE_PACKAGE + "PlainComposer#onOpen"), rowsOf(listing, "/plainWin"));
            assertEquals(List.of(), rowsOf(listing, "/directWin"));
            assertEquals(List.of("onClick " + FIXTURE_PACKAGE + "ClauseComposer#several",
                    "onDoubleClick " + FIXTURE_PACKAGE + "ClauseComposer#several"), rowsOf(listing, "/clauseWin/first"));
            assertEquals(List.of("onDoubleClick " + FIXTURE_PACKAGE + "ClauseComposer#several"),
                    rowsOf(listing, "/clauseWin/second"));
            assertUndetermined(listing, "/clauseWin", "selectorUnparsable", "#first[");
            assertEquals(List.of("onClick " + FIXTURE_PACKAGE + "NestedForwardComposer#onClick$inner$innerWin"),
                    rowsOf(listing, "/nestWin/innerWin/inner"));
            assertEquals(List.of(), rowsOf(listing, "/nestWin"));
            assertUndetermined(listing, "/orphanArea", "classNotFound", FIXTURE_PACKAGE + "AbsentBase");
            assertTrue(listing.get("undetermined").toString().contains(
                    "{\"on\":\"/corruptArea\",\"reason\":\"classUnreadable\""), () -> "listing: " + listing);
        }
    }

    // D21: the listing rides the same render as the page, so a controller that cannot be loaded
    // degrades it to the isolated retry's listing instead of failing the request.
    @ParameterizedTest(name = "a failing controller degrades the listing to the isolated retry [{0}]")
    @MethodSource("versions")
    void failingControllerFallsBackToTheIsolatedListing(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.of(true, 60))) {
            RenderResult r = engine.renderListeners("/listeners/listeners-unreadable.zul", Map.of());

            assertEquals(ControllerOutcome.FAILED, r.getControllers(), () -> describe(r));
            assertTrue(r.getControllerFailure().contains("AbsentType"),
                    () -> "the composer's missing signature type must be what failed: " + r.getControllerFailure());
            JsonObject listing = JsonParser.parseString(r.getListing()).getAsJsonObject();
            assertEquals("failed", listing.get("controllers").getAsString());
            assertEquals(FIXTURE_PACKAGE + "MissingTypeComposer#onClick$btn", handlerOf(listing, "/missingTypeWin/btn"));
        }
    }

    @ParameterizedTest(name = "a hanging controller hits the budget and still lists [{0}]")
    @MethodSource("versions")
    void hangingControllerHitsTheBudgetAndStillLists(Variants.Named version) throws Exception {
        RenderEngine engine = engine(version, null, ControllerPolicy.of(true, 2));
        try {
            long startedAt = System.nanoTime();
            RenderResult r = engine.renderListeners("/listeners/listeners-slow.zul", Map.of());
            long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt);

            assertEquals(ControllerOutcome.FAILED, r.getControllers(), () -> describe(r));
            assertTrue(r.getControllerFailure().contains("budget"), r.getControllerFailure());
            assertTrue(seconds < 30, "the 60 s constructor must be abandoned at the budget, took " + seconds + "s");
            JsonObject listing = JsonParser.parseString(r.getListing()).getAsJsonObject();
            assertEquals(FIXTURE_PACKAGE + "SlowViewModel#go", handlerOf(listing, "/slowWin/go"));
        } finally {
            // As in ControllerExecutionTest: never close the classloader under the abandoned thread.
            if (awaitAbandonedControllerThreads()) {
                engine.close();
            }
        }
    }

    // A command inside a model template is listed once per row ZK rendered. In isolation those
    // rows are PlaceholderInjector's synthetic ones, so the count says nothing about real data.
    @ParameterizedTest(name = "template rows are listed once per placeholder row [{0}]")
    @MethodSource("versions")
    void templateCommandIsListedPerPlaceholderRow(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject listing = listing(engine, "/listeners/listeners-template.zul");

            List<String> pickRows = new ArrayList<>();
            for (JsonElement component : listing.getAsJsonArray("components")) {
                JsonObject c = component.getAsJsonObject();
                if (c.toString().contains("TemplateViewModel#pick")) {
                    pickRows.add(c.get("treePath").getAsString());
                }
            }
            assertEquals(List.of("/window[0]/grid[0]/rows[0]/row[0]/button[0]",
                            "/window[0]/grid[0]/rows[0]/row[1]/button[0]",
                            "/window[0]/grid[0]/rows[0]/row[2]/button[0]"),
                    pickRows, () -> "listing: " + listing);
        }
    }

    // The page answers with a redirect notice (#68), but a listing describes the component tree
    // the render built, so it still lists the listeners on that tree.
    @ParameterizedTest(name = "a page that navigates away still lists what it built [{0}]")
    @MethodSource("versions")
    void redirectingPageStillListsItsTree(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            assertTrue(engine.renderZul("/listeners/listeners-redirect.zul").isRedirected());

            JsonObject listing = listing(engine, "/listeners/listeners-redirect.zul");

            assertEquals(List.of("onClick " + FIXTURE_PACKAGE + "OrderViewModel#save"),
                    rowsOf(listing, "/redirectWin/save"), () -> "listing: " + listing);
        }
    }

    // #150: ZK's Path.getPath throws "ID required" when an ID space owner above the component has
    // no id, as a plain <window> does. Such a component is listed by its tree path instead, and the
    // rest of the page is still listed.
    @ParameterizedTest(name = "a component in an id-less ID space is listed by tree path [{0}]")
    @MethodSource("versions")
    void componentInIdlessIdSpaceIsListedByTreePath(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject listing = listing(engine, "/listeners/listeners-idless-owner.zul");

            assertEquals(0, listing.getAsJsonArray("undetermined").size(), () -> "listing: " + listing);
            JsonObject export = componentWithId(listing, "export");
            assertFalse(export.has("idPath"), () -> "no id path without the owner's id: " + export);
            assertEquals("/window[0]/hlayout[0]/button[0]", export.get("treePath").getAsString());
            assertEquals(1, export.getAsJsonArray("listeners").size(), () -> "listing: " + listing);
            JsonObject ok = componentWithId(listing, "ok");
            String target = ok.getAsJsonArray("listeners").get(0).getAsJsonObject().get("target").getAsString();
            assertEquals("/window[0].onSubmit", target, () -> "listing: " + listing);
        }
    }

    // ------------------------------------------------------------------------------- helpers

    private static RenderEngine engine(Variants.Named version, ForbiddenLoadTracker tracker,
            ControllerPolicy policy) throws Exception {
        ZkClasspathResolver.Resolution res = version.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        List<File> classpath = new ArrayList<>(res.jars);
        classpath.add(listenerFixtureClasses());
        return RenderEngineFactory.create(classpath, FIXTURES, tracker, policy);
    }

    private static File listenerFixtureClasses() {
        File dir = new File(System.getProperty("zkpreview.listenerFixtureClasses", "build/listener-fixture-classes"));
        assertTrue(new File(dir, "com/example/zkpreview/listeners/OrderComposer.class").isFile(),
                "run through Gradle, which builds the listener fixtures first: " + dir);
        assertFalse(new File(dir, "com/example/zkpreview/listeners/AbsentType.class").exists(),
                "the Absent* classes must be left out of the render classpath");
        return dir;
    }

    private static JsonObject listing(RenderEngine engine, String zulPath) {
        RenderResult r = engine.renderListeners(zulPath, Map.of());
        assertTrue(r.isSuccess(), () -> describe(r));
        return JsonParser.parseString(r.getListing()).getAsJsonObject();
    }

    private static void assertListingEquals(String expectedFile, JsonObject actual) throws Exception {
        JsonElement expected = JsonParser.parseString(Files.readString(EXPECTED.resolve(expectedFile)));
        assertEquals(expected, actual, () -> "expected " + expectedFile + "\n  but got: " + actual);
    }

    /** The listed component whose {@code id} is {@code id}. */
    private static JsonObject componentWithId(JsonObject listing, String id) {
        for (JsonElement component : listing.getAsJsonArray("components")) {
            JsonObject c = component.getAsJsonObject();
            if (c.has("id") && id.equals(c.get("id").getAsString())) {
                return c;
            }
        }
        return fail("no component with id " + id + " in " + listing);
    }

    /** The handler of the only listener on the component at {@code idPath}. */
    private static String handlerOf(JsonObject listing, String idPath) {
        for (JsonElement component : listing.getAsJsonArray("components")) {
            JsonObject c = component.getAsJsonObject();
            if (c.has("idPath") && idPath.equals(c.get("idPath").getAsString())) {
                JsonArray rows = c.getAsJsonArray("listeners");
                assertEquals(1, rows.size(), () -> "one listener expected on " + idPath + ": " + c);
                return rows.get(0).getAsJsonObject().get("handler").getAsString();
            }
        }
        return fail("no component " + idPath + " in " + listing);
    }

    /** {@code "<event> <handler>"} for each listener on the component at {@code idPath}; empty if it has none. */
    private static List<String> rowsOf(JsonObject listing, String idPath) {
        List<String> rows = new ArrayList<>();
        for (JsonElement component : listing.getAsJsonArray("components")) {
            JsonObject c = component.getAsJsonObject();
            if (c.has("idPath") && idPath.equals(c.get("idPath").getAsString())) {
                for (JsonElement row : c.getAsJsonArray("listeners")) {
                    JsonObject r = row.getAsJsonObject();
                    rows.add(r.get("event").getAsString() + " " + r.get("handler").getAsString());
                }
            }
        }
        return rows;
    }

    private static void assertUndetermined(JsonObject listing, String on, String reason, String detail) {
        JsonObject expected = new JsonObject();
        expected.addProperty("on", on);
        expected.addProperty("reason", reason);
        expected.addProperty("detail", detail);
        assertTrue(listing.getAsJsonArray("undetermined").contains(expected),
                () -> "expected " + expected + " in " + listing.get("undetermined"));
    }

    private static void clearProbeProperties() {
        System.clearProperty(PROBE_PROPERTY + ".ProbeComposer");
        System.clearProperty(PROBE_PROPERTY + ".ProbeViewModel");
    }

    /** @return {@code true} once no launcher controller thread is alive any more. */
    private static boolean awaitAbandonedControllerThreads() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (controllerThreadAlive()) {
            if (System.nanoTime() > deadline) {
                return false;
            }
            Thread.sleep(100L);
        }
        return true;
    }

    /** Named by {@code AbstractRenderEngine.controllerThreadFactory()}. */
    private static boolean controllerThreadAlive() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.isAlive() && t.getName().startsWith("zk-preview-controllers-")) {
                return true;
            }
        }
        return false;
    }

    private static String describe(RenderResult r) {
        if (r.isSuccess()) {
            return "SUCCESS controllers=" + r.getControllers() + " failure=" + r.getControllerFailure();
        }
        return "FAILURE controllers=" + r.getControllers() + " failure=" + r.getControllerFailure()
                + " error=" + (r.getError() == null ? "(not served)" : r.getError().getMessage());
    }
}
