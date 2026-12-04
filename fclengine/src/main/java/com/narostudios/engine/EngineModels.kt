package com.narostudios.engine

import java.io.File

/** Everything the engine needs to start one JVM. Built by the app from its LaunchPlan; no Android types. */
data class EngineLaunchRequest(
    val javaMajor: Int,
    /** Game libraries followed by the client jar (client jar LAST). */
    val classpath: List<String>,
    val mainClass: String,
    /** JVM arguments from the version JSON. `-cp`/`-Djava.library.path` are rewritten by the engine. */
    val jvmArgs: List<String>,
    val gameArgs: List<String>,
    val gameDir: File,
    val logFile: File,
)
