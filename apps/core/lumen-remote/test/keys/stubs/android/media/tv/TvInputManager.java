// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.media.tv;

import java.util.ArrayList;
import java.util.List;

public class TvInputManager {
    /** Not Android: the inputs this fake projector has. */
    public final List<TvInputInfo> inputs = new ArrayList<>();

    public List<TvInputInfo> getTvInputList() { return inputs; }
}
