/*
 * Copyright 2025 the original author or authors.
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * https://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
@file:Suppress(
    "UnusedProperty", "GrPackage", "GrMethodMayBeStatic", "ConstantConditions", "StatementWithEmptyBody",
    "InfiniteRecursion"
)

package org.openrewrite.gradle

import org.assertj.core.api.Assertions.assertThat
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.*
import org.junit.jupiter.api.io.TempDir
import org.openrewrite.Issue
import org.openrewrite.gradle.condition.DisabledForGradleRange
import org.openrewrite.gradle.condition.EnabledForGradleRange
import org.openrewrite.gradle.fixtures.GradleFixtures.Companion.REPOSITORIES
import org.openrewrite.gradle.fixtures.GradleFixtures.Companion.repositories
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Path

@Suppress("GroovyUnusedAssignment")
class RewriteRunTest : RewritePluginTest {

    override fun taskName(): String = "rewriteRun"

    @DisabledForGradleRange(min = "9.0")
    @Test
    fun `rewrite is isolated from conflicting versions of jackson on the classpath`(
        @TempDir projectDir: File
    ) {
        // This test doesn't definitively _prove_ that our isolation is sufficient
        // Gradle provides no control over how it arbitrarily orders its classpath
        // So even if isolation isn't working at all, this could pass if it happens to put the rewrite's required version
        // of jackson first on the classpath.
        gradleProject(projectDir) {
            buildGradle(
                """
                buildscript {
                    repositories {
                        mavenCentral()
                    }
                    dependencies {
                        classpath("com.fasterxml.jackson.core:jackson-core:2.7.9")
                    }
                }
                plugins {
                    id("java")
                    // nebula brings in jackson 2.5.4
                    id("nebula.integtest") version "7.0.9" apply false
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.java.format.AutoFormat")
                }
            """
            )
            sourceSet("test") {
                java(
                    """
                    package com.foo;

                    public class ATestClass {
                    public void passes() { }
                    }
                """
                )
            }
        }

        val buildResult = runGradle(projectDir, taskName())
        val taskResult = buildResult.task(":${taskName()}")!!
        assertThat(taskResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
    }

    @Test
    fun `rewriteRun will alter the source file according to the provided active recipe`(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.gradle.SayHello
                recipeList:
                  - org.openrewrite.java.ChangeMethodName:
                      methodPattern: org.openrewrite.before.HelloWorld sayGoodbye()
                      newMethodName: sayHello
                  - org.openrewrite.java.ChangePackage:
                      oldPackageName: org.openrewrite.before
                      newPackageName: org.openrewrite.after
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.gradle.SayHello", "org.openrewrite.java.format.AutoFormat")
                }
            """
            )
            sourceSet("main") {
                java(
                    """
                    package org.openrewrite.before;

                    public class HelloWorld { public static void sayGoodbye() {System.out.println("Hello world");
                        }public static void main(String[] args) {   sayGoodbye(); }
                    }
                """
                )
            }
        }
        assertThat(File(projectDir, "build.gradle").exists()).isTrue
        val buildResult = runGradle(projectDir, taskName())
        val taskResult = buildResult.task(":${taskName()}")!!


        assertThat(taskResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val sourceFileAfter = File(projectDir, "src/main/java/org/openrewrite/after/HelloWorld.java")
        assertThat(sourceFileAfter.exists()).isTrue
        val expected =
            //language=java
            """
                package org.openrewrite.after;

                public class HelloWorld {
                    public static void sayHello() {
                        System.out.println("Hello world");
                    }

                    public static void main(String[] args) {
                        sayHello();
                    }
                }
            """.trimIndent()
        assertThat(sourceFileAfter.readText()).isEqualTo(expected)
    }

    @EnabledForGradleRange(min = "6.8")
    @Test
    fun `rewriteRun will alter the ISO-8859-1 encoded source file according to the provided active recipe`(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.gradle.SayHello
                recipeList:
                  - org.openrewrite.java.ChangeMethodName:
                      methodPattern: org.openrewrite.before.HelloWorld sayGoodbye()
                      newMethodName: sayHello
                  - org.openrewrite.java.ChangePackage:
                      oldPackageName: org.openrewrite.before
                      newPackageName: org.openrewrite.after
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.gradle.SayHello", "org.openrewrite.java.format.AutoFormat")
                }

                tasks.compileJava {
                    options.encoding = "ISO-8859-1"
                }
            """
            )
            sourceSet("main", sourceCharset = StandardCharsets.ISO_8859_1) {
                java(
                    """
                    package org.openrewrite.before;

                    /**
                     * Special characters defined in ISO-8859-1: Üäöéèàñ
                     */
                    public class HelloWorld { public static void sayGoodbye() {System.out.println("Hello world");
                        }public static void main(String[] args) {   sayGoodbye(); }
                    }
                """
                )
            }
        }
        assertThat(File(projectDir, "build.gradle").exists()).isTrue
        val buildResult = runGradle(projectDir, "rewriteRun")
        val taskResult = buildResult.task(":rewriteRun")!!


        assertThat(taskResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val sourceFileAfter = File(projectDir, "src/main/java/org/openrewrite/after/HelloWorld.java")
        assertThat(sourceFileAfter.exists()).isTrue
        val expected =
            //language=java
            """
                package org.openrewrite.after;

                /**
                 * Special characters defined in ISO-8859-1: Üäöéèàñ
                 */
                public class HelloWorld {
                    public static void sayHello() {
                        System.out.println("Hello world");
                    }

                    public static void main(String[] args) {
                        sayHello();
                    }
                }
            """.trimIndent()
        assertThat(sourceFileAfter.readText(StandardCharsets.ISO_8859_1)).isEqualTo(expected)
    }

    @Test
    fun `rewriteRun applies recipe to a multi-project build`(
        @TempDir projectDir: File
    ) {
        val bTestClassExpected = """
                package com.foo;

                import org.junit.Test;

                public class BTestClass {

                    @Test
                    public void passes() {
                        System.out.print("Hello");
                            System.out.println(" world");
                    }
                }
        """.trimIndent()
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.FormatAndAddProperty
                recipeList:
                  - org.openrewrite.java.format.AutoFormat
                  - org.openrewrite.properties.ChangePropertyKey:
                      oldPropertyKey: foo
                      newPropertyKey: bar
            """
            )
            buildGradle(
                """
                plugins {
                    id("org.openrewrite.rewrite")
                    id("java")
                }

                rewrite {
                    activeRecipe("org.openrewrite.FormatAndAddProperty")
                    exclusion("**/BTestClass.java")
                }

                $REPOSITORIES

                subprojects {
                    apply plugin: "java"

                    repositories {
                        mavenCentral()
                    }

                    dependencies {
                        implementation(project(":"))
                        implementation("junit:junit:4.12")
                    }
                }
            """
            )
            subproject("a") {
                sourceSet("test") {
                    java(
                        """
                        package com.foo;

                        import org.junit.Test;

                        public class ATestClass {

                            @Test
                            public void passes() {
                                System.out.print("Hello");
                                    System.out.println(" world");
                            }
                        }
                    """
                    )
                    propertiesFile("test.properties", "foo=baz\n")
                }
            }
            subproject("b") {
                sourceSet("test") {
                    java(bTestClassExpected)
                }
            }
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        //language=java
        val aTestClassExpected = """
            package com.foo;

            import org.junit.Test;

            public class ATestClass {

                @Test
                public void passes() {
                    System.out.print("Hello");
                    System.out.println(" world");
                }
            }
        """.trimIndent()
        val aTestClassFile = File(projectDir, "a/src/test/java/com/foo/ATestClass.java")
        assertThat(aTestClassFile.readText()).isEqualTo(aTestClassExpected)
        val bTestClassFile = File(projectDir, "b/src/test/java/com/foo/BTestClass.java")
        assertThat(bTestClassFile.readText()).isEqualTo(bTestClassExpected)

        val propertiesFile = File(projectDir, "a/src/test/resources/test.properties")
        assertThat(propertiesFile.readText()).isEqualTo("bar=baz\n")
    }

    @Test
    fun `resources in subproject committed to git are correctly processed`(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.ChangeFooToBar
                recipeList:
                  - org.openrewrite.properties.ChangePropertyKey:
                      oldPropertyKey: foo
                      newPropertyKey: bar
            """
            )
            buildGradle(
                """
                plugins {
                    id("org.openrewrite.rewrite")
                    id("java")
                }

                rewrite {
                    activeRecipe("org.openrewrite.ChangeFooToBar")
                }

                $REPOSITORIES

                subprojects {
                    apply plugin: "java"

                    repositories {
                        mavenCentral()
                    }

                    dependencies {
                        implementation(project(":"))
                        implementation("junit:junit:4.12")
                    }
                }
            """.trimIndent()
            )
            subproject("a") {
                sourceSet("main") {
                    propertiesFile("test.properties", "foo=baz\n")
                }
            }
        }
        commitFilesToGitRepo(projectDir)

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val propertiesFile = File(projectDir, "a/src/main/resources/test.properties")
        assertThat(propertiesFile.readText()).isEqualTo("bar=baz\n")
    }

    @Suppress("ClassInitializerMayBeStatic", "StatementWithEmptyBody", "ConstantConditions")
    @Test
    fun `Checkstyle configuration is applied as a style`(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            checkstyleXml(
                """
                <!DOCTYPE module PUBLIC
                    "-//Checkstyle//DTD Checkstyle Configuration 1.2//EN"
                    "https://checkstyle.org/dtds/configuration_1_2.dtd">
                <module name="Checker">
                    <module name="EqualsAvoidNull">
                        <property name="ignoreEqualsIgnoreCase" value="true" />
                    </module>
                </module>
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                    id("checkstyle")
                }

                rewrite {
                    activeRecipe("org.openrewrite.staticanalysis.EqualsAvoidsNull")
                }

                $REPOSITORIES

                dependencies {
                    rewrite("org.openrewrite.recipe:rewrite-static-analysis:latest.release")
                }
            """
            )
            sourceSet("main") {
                java(
                    """
                    package com.foo;

                    public class A {
                        {
                            String s = null;
                            if(s.equals("test")) {}
                            if(s.equalsIgnoreCase("test")) {}
                        }
                    }
                """
                )
            }
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!

        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val aFile = File(projectDir, "src/main/java/com/foo/A.java")
        //language=java
        val aClassExpected = """
            package com.foo;

            public class A {
                {
                    String s = null;
                    if("test".equals(s)) {}
                    if("test".equalsIgnoreCase(s)) {}
                }
            }
        """.trimIndent()
        assertThat(aFile.readText()).isEqualTo(aClassExpected)
    }

    @Test
    fun `can apply non-java recipe to files inside and outside of java resources directories`(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: com.example.RenameSam
                displayName: Rename property keys
                description: Renames property keys named 'sam' to 'samuel'
                recipeList:
                  - org.openrewrite.properties.ChangePropertyKey:
                      oldPropertyKey: sam
                      newPropertyKey: samuel
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("com.example.RenameSam")
                }
            """
            )
            propertiesFile("outside-of-sourceset.properties", "sam=true\n")
            sourceSet("main") {
                propertiesFile("in-sourceset.properties", "sam=true\n")
            }
        }
        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val propertiesTextExpected = "samuel=true\n"
        assertThat(File(projectDir, "outside-of-sourceset.properties").readText()).isEqualTo(propertiesTextExpected)
        assertThat(File(projectDir, "src/main/resources/in-sourceset.properties").readText()).isEqualTo(
            propertiesTextExpected
        )
    }

    @Test
    fun `Recipes that generate sources have those sources written out to disk successfully`(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.AddGradleWrapper
                displayName: Adds a Gradle wrapper
                description: Add wrapper for gradle version 7.4.2
                recipeList:
                  - org.openrewrite.gradle.UpdateGradleWrapper:
                      version: "7.4.2"
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.test.AddGradleWrapper")
                }
            """
            )
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val gradlew = File(projectDir, "gradlew")
        assertThat(gradlew.readText()).isNotEmpty
        val gradlewBat = File(projectDir, "gradlew.bat")
        assertThat(gradlewBat.readText()).isNotEmpty
        // language=properties
        val expectedProps = """
            distributionBase=GRADLE_USER_HOME
            distributionPath=wrapper/dists
            distributionUrl=https\://services.gradle.org/distributions/gradle-7.4.2-bin.zip
            distributionSha256Sum=29e49b10984e585d8118b7d0bc452f944e386458df27371b49b4ac1dec4b7fda
            zipStoreBase=GRADLE_USER_HOME
            zipStorePath=wrapper/dists
        """.trimIndent()
        val gradlePropsFile = File(projectDir, "gradle/wrapper/gradle-wrapper.properties")
        assertThat(gradlePropsFile.readText()).isEqualTo(expectedProps)
        val gradleWrapperJar = File(projectDir, "gradle/wrapper/gradle-wrapper.jar")
        assertThat(gradleWrapperJar.exists()).isTrue
    }

    @Test
    fun gradleDependencyManagement(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.RemoveJacksonCore
                displayName: Remove jackson-core
                description: Remove jackson-core.
                recipeList:
                  - org.openrewrite.gradle.RemoveDependency:
                      groupId: com.fasterxml.jackson.core
                      artifactId: jackson-core
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                def foo() {}
                class A {}


                dependencies {
                    implementation("com.fasterxml.jackson.core:jackson-databind:2.15.2")
                    implementation("com.fasterxml.jackson.core:jackson-core:2.15.2")
                }

                rewrite {
                    activeRecipe("org.openrewrite.test.RemoveJacksonCore")
                }
            """
            )
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        assertThat(projectDir.resolve("build.gradle").readText())
            //language=groovy
            .isEqualTo(
                """
            plugins {
                id("java")
                id("org.openrewrite.rewrite")
            }

            ${repositories(12)}

            def foo() {}
            class A {}


            dependencies {
                implementation("com.fasterxml.jackson.core:jackson-databind:2.15.2")
            }

            rewrite {
                activeRecipe("org.openrewrite.test.RemoveJacksonCore")
            }
            """.trimIndent()
            )
    }


    @EnabledForGradleRange(min = "6.8")
    @Test
    fun dependencyRepositoriesDeclaredInSettings(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.UpgradeJacksonCore
                displayName: Remove jackson-core
                description: Remove jackson-core.
                recipeList:
                  - org.openrewrite.gradle.UpgradeDependencyVersion:
                      groupId: com.fasterxml.jackson.core
                      artifactId: jackson-core
                      newVersion: 2.16.0
            """
            )
            settingsGradle(
                """
                dependencyResolutionManagement {
                    ${repositories(20)}
                }
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                dependencies {
                    implementation("com.fasterxml.jackson.core:jackson-core:2.15.1")
                }

                rewrite {
                    activeRecipe("org.openrewrite.test.UpgradeJacksonCore")
                }
            """
            )
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        assertThat(projectDir.resolve("build.gradle").readText())
            //language=groovy
            .isEqualTo(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                dependencies {
                    implementation("com.fasterxml.jackson.core:jackson-core:2.16.0")
                }

                rewrite {
                    activeRecipe("org.openrewrite.test.UpgradeJacksonCore")
                }
                """.trimIndent()
            )
    }

    @Test
    fun mergeConfiguredAndAutodetectedStyles(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            propertiesFile("gradle.properties", "systemProp.rewrite.activeStyles=org.openrewrite.testStyle")
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/style
                name: org.openrewrite.testStyle
                styleConfigs:
                  - org.openrewrite.java.style.TabsAndIndentsStyle:
                      useTabCharacter: true
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.java.format.AutoFormat")
                }
            """
            )
            sourceSet("main") {
                // Uses spaces, to be converted to tabs
                java(
                    """
                    package com.foo;

                    class A {
                        void bar() {
                            System.out.println("Hello world");
                            // Autodetect should determine no spaces before if-statement parens
                            if(true) {
                            }
                            if(true) {
                            }
                        }
                    }
                """
                )
            }
        }
        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val aFile = projectDir.resolve("src/main/java/com/foo/A.java")
        //language=java
        val expected = """
            package com.foo;

            class A {
            	void bar() {
            		System.out.println("Hello world");
            		// Autodetect should determine no spaces before if-statement parens
            		if(true) {
            		}
            		if(true) {
            		}
            	}
            }
        """.trimIndent()
        val aText = aFile.readText()

        assertThat(aText).isEqualTo(expected)
    }

    @Test
    fun reformatToIntelliJStyle(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.java.format.AutoFormat")
                    activeStyle("org.openrewrite.java.IntelliJ")
                }
            """
            )
            sourceSet("main") {
                java(
                    """
                    package com.foo;

                    class A {
                      void bar() {
                        System.out.println("Hello world");
                        if(true) {
                        }
                        if(true) {
                        }
                      }
                      void baz() {
                        bar();
                        if(true) {
                          baz();
                        }
                      }
                    }
                """
                )
            }
        }
        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val aFile = projectDir.resolve("src/main/java/com/foo/A.java")
        //language=java
        val expected = """
            package com.foo;

            class A {
                void bar() {
                    System.out.println("Hello world");
                    if (true) {
                    }
                    if (true) {
                    }
                }

                void baz() {
                    bar();
                    if (true) {
                        baz();
                    }
                }
            }
        """.trimIndent()
        val aText = aFile.readText()

        assertThat(aText).isEqualTo(expected)
    }

    @EnabledForGradleRange(min = "6.1")
    @Test
    fun groovySourceGetsTypesFromJavaSource(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.FindA
                displayName: Rename build.gradle to build.gradle.kts
                description: Rename build.gradle to build.gradle.kts.
                recipeList:
                  - org.openrewrite.java.search.FindTypes:
                      fullyQualifiedTypeName: com.foo.A
            """
            )
            buildGradle(
                """
                plugins {
                    id("groovy")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.test.FindA")
                }

                dependencies {
                    implementation(localGroovy())
                }

            """
            )
            sourceSet("main") {
                java(
                    """
                    package com.foo;

                    public class A {
                        public static void foo() {
                        }
                    }
                """
                )
                groovyClass(
                    """
                    package com.foo

                    class B {
                        def bar() {
                            new A().foo()
                        }
                    }
                """
                )
            }
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val bFile = projectDir.resolve("src/main/groovy/com/foo/B.groovy")
        //language=groovy
        val bExpected = """
            package com.foo

            class B {
                def bar() {
                    new /*~~>*/A().foo()
                }
            }
        """.trimIndent()
        assertThat(bFile.readText()).isEqualTo(bExpected)
    }

    @EnabledForGradleRange(min = "9.0")
    @Test
    fun kotlinSourceGradle9(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("org.jetbrains.kotlin.jvm") version("2.2.0")
                    id("org.openrewrite.rewrite")
                }
                $REPOSITORIES
                kotlin {
                    jvmToolchain(21)
                }
                rewrite {
                    activeRecipe("org.openrewrite.test.FindString")
                }
            """
            )
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.FindString
                displayName: Find kotlin strings
                description: Finds kotlin strings.
                recipeList:
                  - org.openrewrite.java.search.FindTypes:
                      fullyQualifiedTypeName: kotlin.String
            """
            )
            sourceSet("main") {
                kotlin(
                    """
                    package com.foo

                    class A {
                        fun foo(s: String): String {
                            return s
                        }
                    }
                """
                )
            }
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val aFile = projectDir.resolve("src/main/kotlin/com/foo/A.kt")
        assertThat(aFile.readText().contains("/*~~>*/")).isTrue
    }

    @EnabledForGradleRange(min = "6.1", max = "8.14.3")
    @Test
    fun kotlinSource(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("org.jetbrains.kotlin.jvm") version("1.9.20")
                    id("org.openrewrite.rewrite")
                }
                $REPOSITORIES
                rewrite {
                    activeRecipe("org.openrewrite.test.FindString")
                }
            """
            )
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.FindString
                displayName: Find kotlin strings
                description: Finds kotlin strings.
                recipeList:
                  - org.openrewrite.java.search.FindTypes:
                      fullyQualifiedTypeName: kotlin.String
            """
            )
            sourceSet("main") {
                kotlin(
                    """
                    package com.foo

                    class A {
                        fun foo(s: String): String {
                            return s
                        }
                    }
                """
                )
            }
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val aFile = projectDir.resolve("src/main/kotlin/com/foo/A.kt")
        assertThat(aFile.readText().contains("/*~~>*/")).isTrue
    }

    @Test
    fun `build root and repository root do not need to be the same`(@TempDir repositoryRoot: File) {
        repositoryRoot.apply {
            resolve(".git").apply {
                mkdirs()
                resolve("HEAD").apply {
                    createNewFile()
                    writeText("ref: refs/heads/main")
                }
                resolve("objects").apply {
                    mkdir()
                }
                resolve("refs").apply {
                    mkdir()
                }
                resolve("reftable").apply {
                    mkdir()
                }
            }
        }
        val buildRoot = repositoryRoot.resolve("test-project").apply { mkdirs() }
        gradleProject(buildRoot) {
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.java.format.AutoFormat")
                }
            """
            )
            sourceSet("main") {
                java(
                    """
                    package org.openrewrite.before;

                    import java.util.ArrayList;
                    import java.util.List;

                    public class HelloWorld {
                        public static void main(String[] args) {
                            System.out.print("Hello");
                                System.out.println(" world");
                        }
                    }
                """
                )
            }
        }

        val result = runGradle(buildRoot, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val javaFile = buildRoot.resolve("src/main/java/org/openrewrite/before/HelloWorld.java")
        assertThat(javaFile.readText())
            //language=java
            .isEqualTo(
                """
                package org.openrewrite.before;

                import java.util.ArrayList;
                import java.util.List;

                public class HelloWorld {
                    public static void main(String[] args) {
                        System.out.print("Hello");
                        System.out.println(" world");
                    }
                }
                """.trimIndent()
            )
    }

    @DisabledOnOs(OS.WINDOWS) // A file handle I haven't been able to track down is left open, causing JUnit to fail to clean up the directory on Windows
    @Issue("https://github.com/openrewrite/rewrite-gradle-plugin/issues/176")
    @Test
    fun runRecipeFromProjectDependency(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            settingsGradle(
                """
                rootProject.name = 'multi-project-recipe'

                include("recipe")
                include("product")
            """
            )
            subproject("recipe") {
                buildGradle(
                    """
                    plugins {
                        id("java")
                    }
                """
                )
                sourceSet("main") {
                    yamlFile(
                        "META-INF/rewrite/recipe.yml", """
                        type: specs.openrewrite.org/v1beta/recipe
                        name: com.example.TextToSam
                        displayName: Changes contents of sam.txt
                        description: Change contents of sam.txt to "sam".
                        preconditions:
                          - org.openrewrite.FindSourceFiles:
                              filePattern: "**/sam.txt"
                        recipeList:
                          - org.openrewrite.text.ChangeText:
                              toText: sam
                    """
                    )
                }
            }
            subproject("product") {
                buildGradle(
                    """
                    plugins {
                        id("org.openrewrite.rewrite")
                    }
                    ${repositories(20)}

                    rewrite {
                        activeRecipe("com.example.TextToSam")
                    }

                    dependencies {
                        rewrite(project(":recipe"))
                    }
                """
                )
                textFile("sam.txt", "notsam")
                textFile("jonathan.txt", "jonathan")
            }
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":product:rewriteRun")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val samFile = projectDir.resolve("product/sam.txt")
        assertThat(samFile.readText()).isEqualTo("sam")

        val jonathanFile = projectDir.resolve("product/jonathan.txt")
        assertThat(jonathanFile.readText())
            .`as`("Applicability test should have prevented this file from being altered")
            .isEqualTo("jonathan")
    }

    @EnabledForGradleRange(min = "7.4")
    @Test
    fun `source files record the path and the published coordinate of their project`(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            settingsGradle(
                """
                rootProject.name = 'same-named-projects'

                include("recipe")
                include("orders:api")
                include("billing:api")
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                allprojects {
                    ${repositories(20)}
                }

                rewrite {
                    activeRecipe("com.example.ShowJavaProject")
                }

                dependencies {
                    rewrite(project(":recipe"))
                }
            """
            )
            subproject("recipe") {
                buildGradle(
                    """
                    plugins {
                        id("java")
                    }

                    dependencies {
                        compileOnly("org.openrewrite:rewrite-java:latest.release")
                    }
                """
                )
                sourceSet("main") {
                    java(
                        """
                        package com.example;

                        import org.openrewrite.ExecutionContext;
                        import org.openrewrite.Recipe;
                        import org.openrewrite.Tree;
                        import org.openrewrite.TreeVisitor;
                        import org.openrewrite.java.marker.JavaProject;
                        import org.openrewrite.marker.SearchResult;

                        public class ShowJavaProject extends Recipe {
                            @Override
                            public String getDisplayName() {
                                return "Show the Java project";
                            }

                            @Override
                            public String getDescription() {
                                return "Show the project a source file belongs to.";
                            }

                            @Override
                            public TreeVisitor<?, ExecutionContext> getVisitor() {
                                return new TreeVisitor<Tree, ExecutionContext>() {
                                    @Override
                                    public Tree visit(Tree tree, ExecutionContext ctx) {
                                        if (tree == null) {
                                            return null;
                                        }
                                        JavaProject project = tree.getMarkers().findFirst(JavaProject.class).orElse(null);
                                        if (project == null) {
                                            return tree;
                                        }
                                        JavaProject.Publication p = project.getPublication();
                                        return SearchResult.found(tree, project.getProjectName() + " " + (p == null ?
                                                "unpublished" :
                                                p.getGroupId() + ":" + p.getArtifactId() + ":" + p.getVersion()));
                                    }
                                };
                            }
                        }
                    """
                    )
                }
            }
            subproject("orders/api") {
                buildGradle(
                    """
                    plugins {
                        id("java")
                        id("maven-publish")
                    }

                    group = "com.example"
                    version = "1.0"

                    publishing {
                        publications {
                            maven(MavenPublication) {
                                artifactId = "orders-client"
                                from(components.java)
                            }
                        }
                    }
                """
                )
                sourceSet("main") {
                    java("public class Orders {}")
                }
            }
            subproject("billing/api") {
                buildGradle(
                    """
                    plugins {
                        id("java")
                    }

                    group = "com.example"
                    version = "1.0"
                """
                )
                sourceSet("main") {
                    java("public class Billing {}")
                }
            }
        }

        val result = runGradle(projectDir, taskName())
        assertThat(result.task(":${taskName()}")!!.outcome).isEqualTo(TaskOutcome.SUCCESS)

        assertThat(projectDir.resolve("orders/api/src/main/java/Orders.java").readText())
            .isEqualTo("/*~~(:orders:api com.example:orders-client:1.0)~~>*/public class Orders {}")
        assertThat(projectDir.resolve("billing/api/src/main/java/Billing.java").readText())
            .isEqualTo("/*~~(:billing:api unpublished)~~>*/public class Billing {}")
    }

    @Test
    fun submoduleOfAParallelBuildHasItsDependencies(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.FindLogger
                displayName: Find loggers
                description: Find uses of a type that comes from a dependency.
                recipeList:
                  - org.openrewrite.java.search.FindTypes:
                      fullyQualifiedTypeName: org.slf4j.Logger
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.FindLogger")
                }
            """
            )
            subproject("api") {
                buildGradle(
                    """
                    plugins {
                        id("java")
                    }

                    $REPOSITORIES

                    dependencies {
                        implementation("org.slf4j:slf4j-api:2.0.17")
                    }
                """
                )
                sourceSet("main") {
                    java("public class A { org.slf4j.Logger log; }")
                }
            }
        }
        projectDir.resolve("gradle.properties").appendText("\norg.gradle.parallel=true\n")

        val result = runGradle(projectDir, taskName())
        assertThat(result.task(":${taskName()}")!!.outcome).isEqualTo(TaskOutcome.SUCCESS)

        assertThat(projectDir.resolve("api/src/main/java/A.java").readText())
            .isEqualTo("public class A { /*~~>*/org.slf4j.Logger log; }")
    }

    @Test
    fun overlappingSourceSet(@TempDir buildRoot: File) {
        gradleProject(buildRoot) {
            rewriteYaml(
                """
              type: specs.openrewrite.org/v1beta/recipe
              name: org.openrewrite.Overlaps
              displayName: Find overlaps
              description: Find lombok SneakyThrows annotation and duplicate source files.
              recipeList:
                - org.openrewrite.java.search.FindTypes:
                    fullyQualifiedTypeName: lombok.SneakyThrows
                - org.openrewrite.FindDuplicateSourceFiles
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                sourceSets {
                    create("overlapping") {
                        java.srcDir("src/test/java")
                    }
                }

                rewrite {
                    activeRecipe("org.openrewrite.Overlaps")
                }

                dependencies {
                    rewrite("org.openrewrite.recipe:rewrite-all:latest.integration")
                    testImplementation("org.projectlombok:lombok:latest.release")
                }
            """
            )
            sourceSet("test") {
                java(
                    """
                    package com.foo;

                    import lombok.SneakyThrows;

                    public class ATest {

                        @SneakyThrows
                        public void fail() {
                        }
                    }
                """
                )
            }
        }

        val result = runGradle(buildRoot, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val javaFile = buildRoot.resolve("src/test/java/com/foo/ATest.java")
        assertThat(javaFile.readText())
            //language=java
            .isEqualTo(
                """
                package com.foo;

                import lombok.SneakyThrows;

                public class ATest {

                    @/*~~>*/SneakyThrows
                    public void fail() {
                    }
                }
                """.trimIndent()
            )
    }

    @Issue("https://github.com/openrewrite/rewrite-gradle-plugin/issues/128")
    @Test
    fun deleteFromGitRepository(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("com.test.DeleteYamlKey")
                }
            """.trimIndent()
            )
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: com.test.DeleteYamlKey
                displayName: Delete yaml
                description: Delete yaml.
                recipeList:
                  - org.openrewrite.DeleteSourceFiles:
                      filePattern: "**/foo.yml"
            """.trimIndent()
            )
            sourceSet("main") {
                yamlFile(
                    "foo.yml", """
                  foo: bar
                """.trimIndent()
                )
            }
        }
        gitInit(projectDir.toPath(), "test-project")
        val result = runGradle(projectDir, "rewriteRun")
        val task = result.task(":rewriteRun")!!
        assertThat(task.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val yamlFile = projectDir.resolve("src/main/resources/foo.yml")
        assertThat(yamlFile.exists()).isFalse()
        assertThat(projectDir.resolve("src/main/resources")).doesNotExist()
    }

    fun gitInit(repositoryPath: Path, repositoryName: String) {
        try {
            org.openrewrite.jgit.api.Git.init().setDirectory(repositoryPath.toFile()).call().use { git ->
                //This is required for the maven and gradle plugin. This requirement needs to be removed
                git.remoteSetUrl().setRemoteName("origin").setRemoteUri(
                    org.openrewrite.jgit.transport.URIish().setHost("git@github.com").setPort(80)
                        .setPath("acme/$repositoryName.git")
                )
                    .call()
                git.add().addFilepattern(".").call()
                git.commit().setMessage("init commit").call()
            }
        } catch (e: Exception) {
            throw RuntimeException(e)
        }
    }

    @Test
    fun `parse gradle wrapper properties`(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            buildGradle(
                """
            plugins {
                id("java")
                id("org.openrewrite.rewrite")
            }

            ${repositories(12)}

            rewrite {
                activeRecipe("org.openrewrite.gradle.FindDistributionUrl")
            }
            """.trimIndent()
            )
            propertiesFile(
                "gradle/wrapper/gradle-wrapper.properties", """
            distributionBase=GRADLE_USER_HOME
            distributionPath=wrapper/dists
            distributionUrl=https\://services.gradle.org/distributions/gradle-6.8.3-bin.zip
            zipStoreBase=GRADLE_USER_HOME
            zipStorePath=wrapper/dists
            """.trimIndent()
            )
            rewriteYaml(
                """
            type: specs.openrewrite.org/v1beta/recipe
            name: org.openrewrite.gradle.FindDistributionUrl
            description: Test.
            recipeList:
              - org.openrewrite.properties.search.FindProperties:
                  propertyKey: distributionUrl
            """.trimIndent()
            )
        }
        val result = runGradle(projectDir, taskName())
        val task = result.task(":${taskName()}")!!
        assertThat(task.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val propertiesFile = projectDir.resolve("gradle/wrapper/gradle-wrapper.properties")
        assertThat(propertiesFile.readText())
            .isEqualTo(
                """
                distributionBase=GRADLE_USER_HOME
                distributionPath=wrapper/dists
                distributionUrl=~~>https\://services.gradle.org/distributions/gradle-6.8.3-bin.zip
                zipStoreBase=GRADLE_USER_HOME
                zipStorePath=wrapper/dists
                """.trimIndent()
            )
    }

    // The configuration cache works on Gradle 6.6+, but rewrite-gradle-plugin uses notCompatibleWithConfigurationCache,
    // which is only available on Gradle 7.4+.
    @EnabledForGradleRange(min = "7.4")
    @Issue("https://github.com/openrewrite/rewrite-gradle-plugin/issues/227")
    @Test
    fun `rewriteRun is compatible with the configuration cache`(
        @TempDir projectDir: File
    ) {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("org.openrewrite.rewrite")
                }
                $REPOSITORIES
            """
            )
        }
        val result = runGradle(projectDir, taskName(), "--configuration-cache")
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
    }

    @EnabledForGradleRange(min = "7.4")
    @Test
    fun `JavaVersion marker is added to files in java resources directories`(
        @TempDir projectDir: File,
    ) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.AddJavaApplicationProperty
                displayName: Add a property if has java version
                description: Add a property if has java version.
                preconditions:
                  - org.openrewrite.java.search.HasJavaVersion:
                      version: 17.X
                recipeList:
                  - org.openrewrite.properties.AddProperty:
                      property: has.java.version
                      value: true
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                java {
                    sourceCompatibility = JavaVersion.VERSION_17
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.test.AddJavaApplicationProperty")
                }
            """
            )
            propertiesFile("outside-of-sourceset.properties", "")
            sourceSet("main") {
                java(
                    """
                    package org.openrewrite.before;

                    import java.util.ArrayList;
                    import java.util.List;

                    public class HelloWorld {
                        public static void main(String[] args) {
                            System.out.print("Hello");
                                System.out.println(" world");
                        }
                    }
                """
                )
                propertiesFile("application.properties", "")
            }
            sourceSet("test") {
                propertiesFile("application.properties", "")
            }
        }
        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val propertiesTextExpected = "has.java.version=true"
        assertThat(File(projectDir, "outside-of-sourceset.properties").readText()).isEqualTo("")
        assertThat(File(projectDir, "src/main/resources/application.properties").readText()).isEqualTo(
            propertiesTextExpected
        )
        assertThat(File(projectDir, "src/test/resources/application.properties").readText()).isEqualTo(
            propertiesTextExpected
        )
    }

    @EnabledForGradleRange(min = "7.4")
    @Test
    fun `JavaVersion marker reflects the Java toolchain when source compatibility is unset`(
        @TempDir projectDir: File,
    ) {
        // A build that configures the Java version only through a toolchain (no sourceCompatibility)
        // must still produce a JavaVersion marker with a real major version, not -1. Pin the toolchain
        // to the JVM running the build so no foreign JDK needs to be provisioned.
        val major = Runtime.version().feature()
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.AddJavaApplicationProperty
                displayName: Add a property if has java version
                description: Add a property if has java version.
                preconditions:
                  - org.openrewrite.java.search.HasJavaVersion:
                      version: $major.X
                recipeList:
                  - org.openrewrite.properties.AddProperty:
                      property: has.java.version
                      value: true
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                java {
                    toolchain {
                        languageVersion = JavaLanguageVersion.of($major)
                    }
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.test.AddJavaApplicationProperty")
                }
            """
            )
            sourceSet("main") {
                java(
                    """
                    package org.openrewrite.before;

                    public class HelloWorld {
                        public static void main(String[] args) {
                            System.out.println("Hello world");
                        }
                    }
                """
                )
                propertiesFile("application.properties", "")
            }
        }
        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        assertThat(File(projectDir, "src/main/resources/application.properties").readText())
            .isEqualTo("has.java.version=true")
    }

    @Test
    fun dependencyInScript(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.UpgradeDependencyInScript
                displayName: Add a property if has java version
                description: Add a property if has java version.
                recipeList:
                  - org.openrewrite.gradle.UpgradeDependencyVersion:
                      groupId: com.fasterxml.jackson.core
                      artifactId: jackson-databind
                      newVersion: 2.18.0
            """
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                rewrite {
                    activeRecipe("org.openrewrite.test.UpgradeDependencyInScript")
                }

                apply from: 'dependencies.gradle'
                """
            )
            otherGradleScript(
                "dependencies.gradle", """
                $REPOSITORIES
                dependencies {
                    implementation("com.fasterxml.jackson.core:jackson-databind:2.15.2")
                }
                """
            )
        }
        projectDir.resolve("build").mkdirs()
        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        assertThat(projectDir.resolve("dependencies.gradle").readText())
            //language=groovy
            .isEqualTo(
                """
                $REPOSITORIES
                dependencies {
                    implementation("com.fasterxml.jackson.core:jackson-databind:2.18.0")
                }
            """.trimIndent()
            )
    }

    @EnabledOnJre(JRE.JAVA_17)
    @Test
    fun lombokTypeAttribution(@TempDir projectDir: File) {
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.test.FindLombokGetter
                displayName: Find a getter method generated by lombok
                description: Find a getter method generated by lombok.
                recipeList:
                  - org.openrewrite.java.search.FindMethods:
                      methodPattern: org.openrewrite.before.N getN()
                """.trimIndent()
            )
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                rewrite {
                    activeRecipe("org.openrewrite.test.FindLombokGetter")
                }

                $REPOSITORIES

                dependencies {
                    compileOnly("org.projectlombok:lombok:1.18.34")
                    annotationProcessor("org.projectlombok:lombok:1.18.34")
                }
                """.trimIndent()
            )
            sourceSet("main") {
                java(
                    """
                    package org.openrewrite.before;

                    import lombok.Getter;

                    public class N {
                        @Getter
                        int n;

                        public static void foo() {
                            System.out.println(new N().getN());
                        }
                    }
                    """
                )
            }
        }

        val result = runGradle(projectDir, taskName())
        val rewriteRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val nFile = projectDir.resolve("src/main/java/org/openrewrite/before/N.java")
        assertThat(nFile.readText())
            //language=java
            .isEqualTo(
                """
                package org.openrewrite.before;

                import lombok.Getter;

                public class N {
                    @Getter
                    int n;

                    public static void foo() {
                        System.out.println(/*~~>*/new N().getN());
                    }
                }
                """.trimIndent()
            )
    }
}
