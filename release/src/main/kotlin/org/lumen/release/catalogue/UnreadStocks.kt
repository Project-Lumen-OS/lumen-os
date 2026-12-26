// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import org.lumen.models.Model
import org.lumen.models.words
import org.lumen.release.stockOrder

/**
 * The stocks that users have and nobody here has read: `[catalog]` `unread` of a model or of its family. Their vendor interface is unknown, and Lumen OS sends nothing to such a one, so
 * a trial there has no control of the picture and the focus, and on the models with the eye protection of the MT9681 a covered picture. Lumen OS Live starts nothing there and says what
 * helps. Since 1.0.18 the app says it by itself on every stock that is not in its list. The apps up to 1.0.17 offered to start "anyway", and only a row here closes that for them.
 *
 * An older firmware than ours is told to update. The owner of a newer one is never sent back: an older firmware may not know the parts of a newer projector.
 */
internal object UnreadStocks {
    const val KEY = "unread"
    private val form = Regex("[vV]?[0-9]{1,4}([.][0-9]{1,4}){1,4}")

    /** [offered] are the stocks of [maker] that a build which is out now takes: nobody is sent to one that only the next build knows. */
    fun of(model: Model, maker: String, offered: List<String>): List<RefusedStock> = words(model[Model.CATALOG, KEY].orEmpty()).map { stock ->
        if (!form.matches(stock)) model.refuse(Model.CATALOG, KEY, "has the versions of stocks, not $stock")
        if (stock in model.stocks) model.refuse(Model.CATALOG, KEY, "has $stock, and vendor_firmware has it too. Who has read it takes it out here")
        val needed = offered.maxWith(stockOrder)
        val (has, needs) = listOf(stock, needed).map { it.trimStart('v', 'V') }
        if (stockOrder.compare(stock, needed) < 0) RefusedStock(stock,
            "Lumen OS needs $maker firmware $needs, and this projector has $has. Update the $maker system first: open the settings of the projector, find the system update and start it. Then open Lumen OS Live again. Nothing was changed.",
            "Для Lumen OS нужна прошивка $maker $needs, а на проекторе стоит $has. Сначала обновите систему $maker: откройте настройки проектора, найдите обновление системы и запустите его. Потом снова откройте Lumen OS Live. Ничего не изменилось.")
        else RefusedStock(stock,
            "Lumen OS does not know $maker firmware $has yet. It works with $needs. Please do not put an older firmware on the projector. Choose Send info, it helps us add your version. When it is ready, this app offers the start. Nothing was changed.",
            "Lumen OS пока не знает прошивку $maker $has. Она работает с $needs. Не ставьте на проектор более старую прошивку. Выберите «Отправить сведения», это поможет нам добавить вашу версию. Когда она будет готова, приложение предложит запуск. Ничего не изменилось.")
    }
}
