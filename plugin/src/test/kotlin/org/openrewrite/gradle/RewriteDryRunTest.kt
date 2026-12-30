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
package org.openrewrite.gradle

import org.assertj.core.api.Assertions.assertThat
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.openrewrite.Issue
import org.openrewrite.gradle.condition.EnabledForGradleRange
import org.openrewrite.gradle.fixtures.GradleFixtures.Companion.REPOSITORIES
import java.io.File

@Suppress("GroovyUnusedAssignment")
class RewriteDryRunTest : RewritePluginTest {
    @TempDir
    lateinit var projectDir: File

    override fun taskName(): String = "rewriteDryRun"

    @Test
    fun `rewriteDryRun runs successfully without modifying source files`() {
        //language=java
        val helloWorld = """
            package org.openrewrite.before;

            public class HelloWorld { public static void sayGoodbye() {System.out.println("Hello world");
                }public static void main(String[] args) {   sayGoodbye(); }
            }
        """.trimIndent()
        gradleProject(projectDir) {
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.gradle.SayHello
                description: Test.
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
                java(helloWorld)
            }
        }
        val result = runGradle(projectDir, taskName())
        val rewriteDryRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteDryRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)

        assertThat(
            File(projectDir, "src/main/java/org/openrewrite/before/HelloWorld.java").readText()
        ).isEqualTo(helloWorld)
        assertThat(File(projectDir, "build/reports/rewrite/rewrite.patch").exists()).isTrue
    }

    @Test
    fun `A recipe with optional configuration can be activated directly`() {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES
            """
            )
            sourceSet("main") {
                java(
                    """
                    package org.openrewrite.before;

                    import java.util.List;
                    import java.util.ArrayList;

                    public class HelloWorld {

                        public static void main(String[] args) {
                            System.out.println("Hello world");
                        }
                    }
                """
                )
            }
        }

        val result = runGradle(projectDir, taskName(), "-DactiveRecipe=org.openrewrite.java.OrderImports")
        val rewriteDryRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteDryRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(File(projectDir, "build/reports/rewrite/rewrite.patch").exists()).isTrue
    }

    @EnabledForGradleRange(min = "6.1")
    @Test
    fun multiplatform() {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("org.openrewrite.rewrite")
                    id("org.jetbrains.kotlin.multiplatform") version "2.2.0"
                }
                group = "org.example"
                version = "1.0-SNAPSHOT"

                $REPOSITORIES

                kotlin {
                    jvmToolchain(17)
                    jvm()

                    sourceSets {
                        commonMain {
                            dependencies {
                            }
                        }
                        commonTest {
                            dependencies {
                            }
                        }
                        jvmMain {
                        }
                        jvmTest {
                        }
                    }
                }
            """
            )
            settingsGradle(
                """
                pluginManagement {
                    repositories {
                        mavenLocal()
                        maven { url = uri("https://plugins.gradle.org/m2") }
                        gradlePluginPortal()
                    }
                }
                rootProject.name = "example"
            """
            )
            sourceSet("commonMain") {
                kotlin(
                    """
                    class HelloWorld {
                        fun sayHello() {
                            println("Hello world")
                        }
                    }
                """
                )
            }
        }
        val result = runGradle(projectDir, taskName(), "-DactiveRecipe=org.openrewrite.kotlin.FindKotlinSources")
        val rewriteDryRunResult = result.task(":${taskName()}")!!

        assertThat(rewriteDryRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(File(projectDir, "build/reports/rewrite/rewrite.patch").exists()).isTrue
    }

    // The configuration cache works on Gradle 6.6+, but rewrite-gradle-plugin uses notCompatibleWithConfigurationCache,
    // which is only available on Gradle 7.4+.
    @EnabledForGradleRange(min = "7.4")
    @Issue("https://github.com/openrewrite/rewrite-gradle-plugin/issues/227")
    @Test
    fun `rewriteDryRun is compatible with the configuration cache`() {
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
        val rewriteDryRunResult = result.task(":${taskName()}")!!
        assertThat(rewriteDryRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
    }

    @EnabledForGradleRange(min = "6.1")
    @Test
    fun `rewriteDryRun is compatible with AGP version 8 and over`() {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("com.android.application") version "8.6.0"
                    id("org.openrewrite.rewrite")
                }

                group = "org.example"
                version = "1.0-SNAPSHOT"

                android {
                    namespace = "example"
                    compileSdkVersion 30
                }

                dependencies {
                    implementation("com.google.guava:guava:33.3.0-android")
                }
                """
            )
            sourceSet("main") {
                java(
                    """
                    import java.util.List;
                    import java.util.Collections;

                    class HelloWorld {
                        HelloWorld() {
                            super();
                        }
                    }
                    """
                )
            }
        }
        val result = runGradle(projectDir, taskName(), "-DactiveRecipe=org.openrewrite.java.OrderImports")
        val rewriteDryRunResult = result.task(":${taskName()}")!!

        assertThat(rewriteDryRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val patchFile = File(projectDir, "build/reports/rewrite/rewrite.patch")
        assertThat(patchFile).exists()
        assertThat(patchFile.readText().trim())
            .containsOnlyOnce(
                """
                -import java.util.List;
                 import java.util.Collections;
                +import java.util.List;
                """.trimIndent()
            )
    }

    @EnabledForGradleRange(min = "6.1", max = "8.14.3")
    @ParameterizedTest
    @ValueSource(strings = ["7.0.4", "4.2.2"])
    fun `rewriteDryRun is compatible with AGP version 4 and over`(pluginVersion: String) {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("com.android.application") version "$pluginVersion"
                    id("org.openrewrite.rewrite")
                }

                group = "org.example"
                version = "1.0-SNAPSHOT"

                android {
                    namespace = "example"
                    compileSdkVersion 30
                }

                dependencies {
                    implementation("com.google.guava:guava:33.3.0-android")
                }
                """
            )
            sourceSet("main") {
                java(
                    """
                    import java.util.List;
                    import java.util.Collections;

                    class HelloWorld {
                        HelloWorld() {
                            super();
                        }
                    }
                    """
                )
            }
        }
        val result = runGradle(projectDir, taskName(), "-DactiveRecipe=org.openrewrite.java.OrderImports")
        val rewriteDryRunResult = result.task(":${taskName()}")!!

        assertThat(rewriteDryRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val patchFile = File(projectDir, "build/reports/rewrite/rewrite.patch")
        assertThat(patchFile).exists()
        assertThat(patchFile.readText().trim())
            .containsOnlyOnce(
                """
                -import java.util.List;
                 import java.util.Collections;
                +import java.util.List;
                """.trimIndent()
            )
    }

    @Issue("https://github.com/openrewrite/rewrite-gradle-plugin/issues/441")
    @Test
    fun `throwOnParseFailures fails the build when parsing fails`() {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.FindSourceFiles")
                    throwOnParseFailures = true
                }
                """
            )
            textFile(
                "broken.yml",
                """
                key: value
                  - invalid indentation
                    foo: [unclosed
                """.trimIndent()
            )
        }
        val result = runGradleAndFail(projectDir, taskName())
        assertThat(result.output).contains("Fix the parse failures or set throwOnParseFailures to false to continue")
    }

    @EnabledIfEnvironmentVariable(named = "ANDROID_HOME", matches = ".*")
    @EnabledForGradleRange(min = "5.0", max = "7.6.4")
    @Test
    fun `rewriteDryRun is compatible with AGP version 3`() {
        gradleProject(projectDir) {
            buildGradle(
                """
                 buildscript {
                    dependencies {
                        classpath 'com.android.tools.build:gradle:3.4.0'
                    }
                }

                plugins {
                    id("org.openrewrite.rewrite")
                }

                apply plugin: 'com.android.application'

                group = "org.example"
                version = "1.0-SNAPSHOT"

                android {
                   compileSdkVersion 28
                }
            """
            )
            sourceSet("main") {
                java(
                    """
                    import java.util.List;
                    import java.util.Collections;

                    class HelloWorld {
                        HelloWorld() {
                            super();
                        }
                    }
                """
                )
            }
        }
        val result = runGradle(projectDir, taskName(), "-DactiveRecipe=org.openrewrite.java.OrderImports")
        val rewriteDryRunResult = result.task(":${taskName()}")!!

        assertThat(rewriteDryRunResult.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(File(projectDir, "build/reports/rewrite/rewrite.patch")).exists()
    }

    @Test
    fun `gradle wrapper files are parsed once in a multi-project build`() {
        wrapperProject()
        val result = runGradle(projectDir, taskName())

        assertThat(result.task(":${taskName()}")!!.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(result.output).containsOnlyOnce("would make changes to gradle/wrapper/gradle-wrapper.properties")
    }

    @Test
    fun `gradle wrapper files can be excluded`() {
        wrapperProject("exclusion(\"gradle/wrapper/gradle-wrapper.properties\")")
        val result = runGradle(projectDir, taskName())

        assertThat(result.task(":${taskName()}")!!.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(result.output).contains("Applying recipes would make no changes")
    }

    private fun wrapperProject(rewriteConfiguration: String = "") {
        gradleProject(projectDir) {
            buildGradle(
                """
                plugins {
                    id("java")
                    id("org.openrewrite.rewrite")
                }

                $REPOSITORIES

                rewrite {
                    activeRecipe("org.openrewrite.gradle.FindDistributionUrl")
                    $rewriteConfiguration
                }
            """
            )
            propertiesFile(
                "gradle/wrapper/gradle-wrapper.properties",
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-6.8.3-bin.zip"
            )
            rewriteYaml(
                """
                type: specs.openrewrite.org/v1beta/recipe
                name: org.openrewrite.gradle.FindDistributionUrl
                description: Test.
                recipeList:
                  - org.openrewrite.properties.search.FindProperties:
                      propertyKey: distributionUrl
            """
            )
            subproject("a") {
                buildGradle("plugins { id('java') }")
            }
            subproject("b") {
                buildGradle("plugins { id('java') }")
            }
        }
    }
}
