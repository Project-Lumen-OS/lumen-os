// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

/** Runs the plain-JVM tests: sh apps/home/test/data/run.sh */
public final class AllTests {
    public static void main(String[] a) throws Exception {
        IntentGuardTest.run();
        HeroArtTest.run();
        ResolutionTest.run();
        GfxTest.run();
        CecNamesTest.run();
        PortChipTest.run();
        TmdbTest.run();
        MirrorTileTest.run();
        ProjectorTargetTest.run();
        TileRuleTest.run();
        System.out.println("tests passed=" + T.passed + " failed=" + T.failed);
        System.exit(T.failed == 0 ? 0 : 1);
    }
}
