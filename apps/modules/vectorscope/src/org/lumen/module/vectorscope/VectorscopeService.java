// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.vectorscope;

import org.lumen.scopes.ScopeService;
import org.lumen.scopes.Scopes;

/** Vectorscope's run service: Lumen Core binds it while the Vectorscope row is on (lumen-scopes ScopeService, VectorScope). */
public final class VectorscopeService extends ScopeService {
    @Override protected String tag() { return "LumenVectorscope"; }

    @Override protected String titleKey() { return "vectorscope_row"; }

    @Override protected Scopes.Scope scope(String title) { return new Scopes.VectorScope(title); }
}
