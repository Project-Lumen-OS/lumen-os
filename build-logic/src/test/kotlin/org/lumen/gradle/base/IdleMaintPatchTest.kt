// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import java.net.URLClassLoader
import javax.tools.ToolProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.put

/**
 * The nightly care for the storage while vold checks a USB stick (lineage/patches/storage): its start and its stop come on the main thread of the system, and
 * one that waits for vold there stops everything. The two methods stand in the patch as a whole, so they are taken from there and compiled over a handler that is
 * busy with the mount.
 */
class IdleMaintPatchTest {
    @TempDir
    lateinit var dir: File

    private val changes = File(System.getProperty("repository"), "lineage/patches/storage/0001-idle-maintenance-off-the-main-thread.patch").readText().split("\n--- a/").drop(1)
    private fun lines(file: String, sign: Char) = changes.single { it.substringBefore('\n').endsWith("/$file.java") }.lines().drop(2).filter { it.startsWith(sign) }.map { it.drop(1) }

    private class Job(private val name: String) : Runnable {
        override fun run() = Unit
        override fun toString() = name
    }

    private val service: Any by lazy {
        val source = dir.put("StorageManagerService.java", BEFORE + lines("StorageManagerService", '+').joinToString("\n") + "\n}\n")
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", "$dir/classes", "$source"))
        URLClassLoader(arrayOf(File(dir, "classes/").toURI().toURL())).loadClass("StorageManagerService").getConstructor().newInstance()
    }

    private fun call(method: String, vararg job: Job) = service.javaClass.getDeclaredMethod(method, *job.map { Runnable::class.java }.toTypedArray()).apply { isAccessible = true }.invoke(service, *job)
    /** What vold hears, now that the stick is mounted. */
    private fun mounted() = call("mounted").toString()

    private val tonight = Job("tonight")

    @Test
    fun `vold is asked behind the mount, and in order`() {
        call("postRunIdleMaint", tonight)
        assertEquals("[run tonight]", mounted())
        call("postAbortIdleMaint", tonight)
        assertEquals("[abort tonight]", mounted())
    }

    /** The answer of vold to the stop is what plans the next night, so that one goes out in any case. */
    @Test
    fun `a start that still waits does not run once the projector is in use`() {
        call("postRunIdleMaint", tonight)
        call("postRunIdleMaint", Job("another"))
        call("postAbortIdleMaint", tonight)
        assertEquals("[run another, abort tonight]", mounted())
    }

    @Test
    fun `the job has no other way to vold`() {
        assertEquals(listOf("ms.runIdleMaint(mFinishCallback);", "ms.abortIdleMaint(mFinishCallback);"), lines("MountServiceIdler", '-').map { it.trim() })
        assertEquals(listOf("ms.postRunIdleMaint(mFinishCallback);", "ms.postAbortIdleMaint(mFinishCallback);"), lines("MountServiceIdler", '+').map { it.trim() })
    }

    private companion object {
        /** As much of the service as the two touch. */
        const val BEFORE = """
import java.util.ArrayList;
import java.util.List;

public class StorageManagerService {
    static final int H_RUN_IDLE_MAINT = 11, H_ABORT_IDLE_MAINT = 12;

    class Message {
        int what;
        Object obj;
        void sendToTarget() { mHandler.waiting.add(this); }
    }

    class Handler {
        final List<Message> waiting = new ArrayList<>();
        Message obtainMessage(int what, Object obj) {
            Message m = new Message();
            m.what = what;
            m.obj = obj;
            return m;
        }
        void removeMessages(int what, Object obj) { waiting.removeIf(m -> m.what == what && m.obj == obj); }
    }

    final Handler mHandler = new Handler();

    List<String> mounted() {
        List<String> vold = new ArrayList<>();
        for (Message m : mHandler.waiting) vold.add((m.what == H_RUN_IDLE_MAINT ? "run " : "abort ") + m.obj);
        mHandler.waiting.clear();
        return vold;
    }
"""
    }
}
