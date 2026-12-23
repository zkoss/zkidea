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
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code GET /<page>.zul?bindings=json} at the engine level (FR-33, #159), on three pinned ZK
 * releases: the binding annotations ZK would reject or silently ignore, read from the page
 * definition without a render.
 */
class BindingCheckTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");
    private static final String PAGE = "/bindings/problems.zul";
    private static final String VALUE_COLLISION_PAGE = "/bindings/value-collision.zul";
    private static final String FIXTURE_PACKAGE = "com.example.zkpreview.listeners.";
    /** {@code XelFunctions.CALLED_PROPERTY}; the class is not on this JVM's classpath. */
    private static final String XEL_CALLED_PROPERTY = "zkpreview.xelFunction.called";

    static Stream<Variants.Named> versions() {
        return Variants.pinnedReleases();
    }

    // problems.zul lines 3-16 hold one mistake each; lines 18-28 are valid bindings that must stay
    // silent (a self.* argument, a declared taglib function, a non-literal command, converters, ...).
    @ParameterizedTest(name = "every kind of problem is reported, and nothing else [{0}]")
    @MethodSource("versions")
    void everyKindOfProblemIsReported(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject answer = check(engine, PAGE);

            assertTrue(answer.get("mvvm").getAsBoolean(), () -> "answer: " + answer);
            assertEquals(List.of(
                    "3 expressionSyntax label value @load value=vm.total +",
                    "4 expressionSyntax button onClick @command value=\\'save\\'",
                    "5 expressionSyntax button onClick @command n=vm.total +",
                    "6 misplacedAnnotation combobox selectedItem @command value='picked'",
                    "7 misplacedAnnotation button onClick @load value=vm.handler",
                    "8 missingValue label value @load null=null",
                    "9 expressionSyntax label value @load value=fn:nope(vm.total)",
                    "10 expressionSyntax label value @load value=vm.hidden +",
                    "14 expressionSyntax listcell label @load value=row.name ? (in template)"),
                    summaries(answer), () -> "answer: " + answer);
        }
    }

    @ParameterizedTest(name = "a problem names the page, ZK's message and the template it sits in [{0}]")
    @MethodSource("versions")
    void problemCarriesItsContext(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject answer = check(engine, PAGE);

            assertEquals(1, answer.get("schemaVersion").getAsInt());
            assertEquals("skipped", answer.get("controllers").getAsString());
            JsonObject escaped = problemAt(answer, 4);
            assertEquals(PAGE, escaped.get("file").getAsString());
            assertFalse(escaped.get("inTemplate").getAsBoolean());
            assertTrue(escaped.get("message").getAsString().contains("Failed to parse the expression"),
                    () -> "ZK's own message: " + escaped);
            JsonObject templated = problemAt(answer, 14);
            assertTrue(templated.get("inTemplate").getAsBoolean(), () -> "answer: " + templated);
            JsonObject missing = problemAt(answer, 8);
            assertTrue(missing.get("argument").isJsonNull() && missing.get("expression").isJsonNull(),
                    () -> "a missing value has no argument to show: " + missing);
        }
    }

    // The check reads the page definition and never renders, so even with controllers on no
    // ViewModel class is loaded -- the same tracker records loads once a render runs them.
    @ParameterizedTest(name = "the check loads no controller class, even with controllers on [{0}]")
    @MethodSource("versions")
    void checkLoadsNoControllerClass(Variants.Named version) throws Exception {
        ForbiddenLoadTracker tracker = new ForbiddenLoadTracker(List.of(FIXTURE_PACKAGE));
        try (RenderEngine engine = engine(version, tracker, ControllerPolicy.of(true, 60))) {
            check(engine, PAGE);
            check(engine, "/bindings/clean.zul");

            assertEquals(List.of(), tracker.getAttempts());
            engine.renderZul("/bindings/clean.zul");
            assertFalse(tracker.getAttempts().isEmpty(), "control: a render does load the ViewModel");
        }
    }

    // Shadow elements are ShadowInfo, not ComponentInfo, in the page definition: their own
    // annotations and those of the elements inside them are both checked. ZK keeps a shadow
    // element's content as a template, created on demand, so that content is "in template".
    @ParameterizedTest(name = "shadow elements and their children are checked [{0}]")
    @MethodSource("versions")
    void shadowElementsAreChecked(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject answer = check(engine, "/bindings/shadow.zul");

            assertEquals(List.of(
                    "2 expressionSyntax forEach items @load value=vm.rows +",
                    "3 expressionSyntax label value @load value=each.name ? (in template)",
                    "5 expressionSyntax if test @load value=vm.flag +",
                    "6 expressionSyntax label value @load value=vm.inner + (in template)"),
                    summaries(answer), () -> "answer: " + answer);
        }
    }

    // The check compiles expressions and never evaluates them, so a function a <?xel-method?>
    // declares is resolved (an undeclared one is reported) but never called.
    @ParameterizedTest(name = "an xel-method function is resolved, never called [{0}]")
    @MethodSource("versions")
    void xelMethodIsResolvedNeverCalled(Variants.Named version) throws Exception {
        System.clearProperty(XEL_CALLED_PROPERTY);
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject answer = check(engine, "/bindings/xel-method.zul");

            assertEquals(List.of("4 expressionSyntax label value @load value=fx:whisper(vm.name)"),
                    summaries(answer), () -> "answer: " + answer);
            assertNull(System.getProperty(XEL_CALLED_PROPERTY), "the check called the project's function");
        }
    }

    // ZK's annotation parser files an unnamed argument under "value", and a named argument called
    // value under the same key, so @command('save', value=vm.name) carries two values. Each compiles
    // on its own, but the binder accepts one and throws when the page loads. Lines 6-7 (another
    // named argument, an array for a named argument) are valid and stay silent.
    @ParameterizedTest(name = "an unnamed argument beside value= is reported [{0}]")
    @MethodSource("versions")
    void valueCollisionIsReported(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject answer = check(engine, VALUE_COLLISION_PAGE);

            assertEquals(List.of(
                    "2 multipleValues button onClick @command value='save', vm.name",
                    "3 multipleValues textbox onChange @command value='changeStatus', self.value",
                    "4 multipleValues checkbox onCheck @global-command value='flagged', self.checked",
                    "5 multipleValues label value @load value=vm.name, vm.name"),
                    summaries(answer), () -> "answer: " + answer);
            String message = problemAt(answer, 2).get("message").getAsString();
            assertTrue(message.contains("only allow one string of @command"), () -> "the binder's own message: " + message);
        }
    }

    @ParameterizedTest(name = "control: the binder rejects an unnamed argument beside value= at load [{0}]")
    @MethodSource("versions")
    void binderRejectsValueCollision(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.of(true, 60))) {
            RenderResult r = engine.renderZul(VALUE_COLLISION_PAGE);

            String failure = String.valueOf(r.getControllerFailure());
            assertTrue(failure.contains("only allow one string of @"),
                    () -> "render: controllers=" + r.getControllers() + " failure=" + r.getControllerFailure());
        }
    }

    @ParameterizedTest(name = "a page with valid bindings has no problems [{0}]")
    @MethodSource("versions")
    void cleanPageHasNoProblems(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject answer = check(engine, "/bindings/clean.zul");

            assertTrue(answer.get("mvvm").getAsBoolean());
            assertEquals(0, answer.getAsJsonArray("problems").size(), () -> "answer: " + answer);
        }
    }

    // A page whose only binding lacks its value is still an MVVM page: no expression is compiled
    // for it, yet the answer must not claim there is nothing to check.
    @ParameterizedTest(name = "a page with only a missing value is still MVVM [{0}]")
    @MethodSource("versions")
    void pageWithOnlyMissingValueIsStillMvvm(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject answer = check(engine, "/bindings/only-missing-value.zul");

            assertTrue(answer.get("mvvm").getAsBoolean(), () -> "answer: " + answer);
            assertEquals(List.of("2 missingValue label value @load null=null"), summaries(answer));
        }
    }

    @ParameterizedTest(name = "an MVC page has nothing to check [{0}]")
    @MethodSource("versions")
    void mvcPageHasNothingToCheck(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            JsonObject answer = check(engine, "/bindings/mvc.zul");

            assertFalse(answer.get("mvvm").getAsBoolean(), () -> "answer: " + answer);
            assertEquals(0, answer.getAsJsonArray("problems").size());
        }
    }

    // A CE MVC project: no zkbind, and none of the EE jars, whose config registers zkbind classes
    // (ZK 10 and 11 fail to start with zkmax or zkex but without zkbind). An MVC page has nothing
    // to check; a page with any annotation is one ZK itself cannot parse there (its parser reads a
    // binder setting only zkbind configures), so the check answers the failure a render gives.
    @ParameterizedTest(name = "without zkbind an MVC page has nothing to check [{0}]")
    @MethodSource("versions")
    void withoutZkbindAnMvcPageHasNothingToCheck(Variants.Named version) throws Exception {
        ZkClasspathResolver.Resolution res = version.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        List<File> classpath = res.jars.stream()
                .filter(jar -> !jar.getName().matches("(zkbind|zkmax|zkex)-.*"))
                .collect(Collectors.toList());
        assertTrue(classpath.size() < res.jars.size(), "the pinned classpath must carry zkbind to remove");
        try (RenderEngine engine = RenderEngineFactory.create(classpath, FIXTURES, null,
                ControllerPolicy.fromProcessDefault())) {
            JsonObject answer = check(engine, "/bindings/mvc.zul");

            assertFalse(answer.get("mvvm").getAsBoolean(), () -> "answer: " + answer);
            assertEquals(0, answer.getAsJsonArray("problems").size());
            assertFalse(engine.checkBindings(PAGE).isSuccess(), "ZK cannot parse an annotation without zkbind");
            assertFalse(engine.renderZul(PAGE).isSuccess(), "control: nor can a render");
        }
    }

    @ParameterizedTest(name = "a page ZK cannot parse answers the structured failure [{0}]")
    @MethodSource("versions")
    void unparsablePageAnswersTheFailure(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            RenderResult r = engine.checkBindings("/bindings/unparsable.zul");

            assertFalse(r.isSuccess());
            assertFalse(r.isNotServed());
            assertNotNull(r.getError());
            assertEquals("/bindings/unparsable.zul", r.getError().getZulFile(), () -> r.toJson());
        }
    }

    @ParameterizedTest(name = "a missing page is not served [{0}]")
    @MethodSource("versions")
    void missingPageIsNotServed(Variants.Named version) throws Exception {
        try (RenderEngine engine = engine(version, null, ControllerPolicy.fromProcessDefault())) {
            RenderResult r = engine.checkBindings("/bindings/no-such-page.zul");

            assertTrue(r.isNotServed(), () -> r.toJson());
            assertEquals(404, r.getNotServedStatus());
        }
    }

    // ------------------------------------------------------------------------------- helpers

    private static RenderEngine engine(Variants.Named version, ForbiddenLoadTracker tracker,
            ControllerPolicy policy) throws Exception {
        ZkClasspathResolver.Resolution res = version.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        List<File> classpath = new ArrayList<>(res.jars);
        File fixtures = new File(System.getProperty("zkpreview.listenerFixtureClasses", "build/listener-fixture-classes"));
        assertTrue(new File(fixtures, "com/example/zkpreview/listeners/OrderViewModel.class").isFile(),
                "run through Gradle, which builds the listener fixtures first: " + fixtures);
        classpath.add(fixtures);
        return RenderEngineFactory.create(classpath, FIXTURES, tracker, policy);
    }

    private static JsonObject check(RenderEngine engine, String zulPath) {
        RenderResult r = engine.checkBindings(zulPath);
        assertTrue(r.isSuccess(), () -> r.toJson());
        return JsonParser.parseString(r.getListing()).getAsJsonObject();
    }

    /** {@code "<line> <kind> <tag> <attribute> @<annotation> <argument>=<expression>[ (in template)]"} per problem. */
    private static List<String> summaries(JsonObject answer) {
        List<String> lines = new ArrayList<>();
        for (JsonElement element : answer.getAsJsonArray("problems")) {
            JsonObject p = element.getAsJsonObject();
            lines.add(p.get("line").getAsInt() + " " + p.get("kind").getAsString() + " " + p.get("tag").getAsString()
                    + " " + p.get("attribute").getAsString() + " @" + p.get("annotation").getAsString()
                    + " " + text(p.get("argument")) + "=" + text(p.get("expression"))
                    + (p.get("inTemplate").getAsBoolean() ? " (in template)" : ""));
        }
        return lines;
    }

    private static String text(JsonElement value) {
        return value == null || value.isJsonNull() ? "null" : value.getAsString();
    }

    private static JsonObject problemAt(JsonObject answer, int line) {
        JsonArray problems = answer.getAsJsonArray("problems");
        for (JsonElement element : problems) {
            if (element.getAsJsonObject().get("line").getAsInt() == line) {
                return element.getAsJsonObject();
            }
        }
        return fail("no problem on line " + line + " in " + answer);
    }
}
