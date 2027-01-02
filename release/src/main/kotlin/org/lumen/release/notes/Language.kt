// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import org.lumen.models.ReleaseVersion
import org.lumen.release.Way

/** What every page of a release says in each language, around its own notes. `{maker}` stands for the maker of the projector. */
enum class Language {
    EN {
        override val or = " or "
        override fun title(beta: Int, model: String, way: Way) = "**Beta $beta for $model.**" + if (way == Way.LIVE) " Lumen OS Live only." else ""
        override val update = "An installed Lumen OS gets this beta over the internet: Lumen OS update in the settings. The update is downloaded in full, your data stays."
        override fun starts(stocks: String) = "Lumen OS Live starts with {maker} firmware $stocks."
        override fun installs(stocks: String) = "It can be installed for good on {maker} firmware $stocks. The install erases everything on the projector."
        override val liveAlone = "Lumen OS Live starts beside the system of {maker} and changes nothing in it: restart the projector and {maker} is back. This beta cannot be installed for good."
        override fun app(address: String) = "You need not download the files here, the app Lumen OS Live gets them by itself: $address"
        override fun newSince(last: ReleaseVersion) = "What is new since ${if (last.number > 0) "beta ${last.number}" else "$last"}"
        override val first = "The first beta for this projector. What is inside"
        override val inside = listOf("The menu of the projector with the settings that the system of {maker} has on this model.",
            "Lumen Home, Files, the keyboard, and screen mirroring from phones and Windows.",
            "Lumen Store with add-ons and apps: Lumen AirPlay, Lumen Play, Network control (beta).")
        override val tested = "What is new was checked by tests only so far. If something does not work, send a report from All settings, General, Help."
        override fun guide(address: String) = "How to install, update and go back to the system of {maker}: $address"
        override fun version(version: ReleaseVersion) = "Lumen OS ${version.base} beta ${version.number}."
        override val whole = "The full update is downloaded, your data stays."
        override fun announced(betas: Boolean) = if (betas) "**New betas of Lumen OS**" else "**A new version of Lumen OS**"
        override fun row(model: String, version: ReleaseVersion, way: Way) = "$model: ${if (version.number > 0) "beta ${version.number}" else "$version"}" + if (way == Way.LIVE) ", $liveOnly" else ""
        override val liveOnly = "Lumen OS Live only"
        override val forAll = "What is new"
        override fun only(models: String) = "New for $models"
        override fun allBut(models: String) = "New for all but $models"
        override val get = "Lumen OS is installed: Lumen OS update in the settings, for a beta with the switch Beta. Your data stays. Lumen OS Live: open the app, it offers the new version by itself."
        override fun wave(address: String) = "The versions with their files and guides: $address"
        override val forSome = "New for some projectors"
        override fun firstOf(models: String) = "The first beta for $models. What is inside"
        override val versions = "Versions"
        override val columns = listOf("Projector", "Version", "Image for Lumen OS Live", "Guide")
        override val megabytes = "MB"
        override val how = "How to get it"
    },
    RU {
        override val or = " или "
        override fun title(beta: Int, model: String, way: Way) = "**Бета $beta для $model.**" + if (way == Way.LIVE) " Только Lumen OS Live." else ""
        override val update = "На установленной Lumen OS бета приходит через интернет: «Обновление Lumen OS» в настройках. Обновление скачивается целиком, ваши данные сохраняются."
        override fun starts(stocks: String) = "Lumen OS Live запускается с прошивкой {maker} $stocks."
        override fun installs(stocks: String) = "Насовсем ставится на прошивку {maker} $stocks. Установка стирает всё на проекторе."
        override val liveAlone = "Lumen OS Live запускается рядом с системой {maker} и ничего в ней не меняет: перезапустите проектор, и {maker} на месте. Установки насовсем в этой бете нет."
        override fun app(address: String) = "Файлы отсюда скачивать не надо, приложение Lumen OS Live берёт их само: $address"
        override fun newSince(last: ReleaseVersion) = "Что нового с ${if (last.number > 0) "беты ${last.number}" else "$last"}"
        override val first = "Первая бета для этого проектора. Что внутри"
        override val inside = listOf("Меню проектора с настройками, которые есть в системе {maker} этой модели.",
            "Главный экран Lumen, «Файлы», клавиатура и повтор экрана с телефонов и Windows.",
            "Lumen Store с дополнениями и приложениями: Lumen AirPlay, Lumen Play, «Управление по сети (бета)».")
        override val tested = "Новое пока проверено только тестами. Если что-то работает не так, отправьте отчёт из «Все настройки», «Общие», «Помощь»."
        override fun guide(address: String) = "Как поставить, обновить и вернуть систему {maker}: $address"
        override fun version(version: ReleaseVersion) = "Lumen OS ${version.base} бета ${version.number}."
        override val whole = "Обновление скачивается целиком, ваши данные сохраняются."
        override fun announced(betas: Boolean) = if (betas) "**Новые беты Lumen OS**" else "**Новая версия Lumen OS**"
        override fun row(model: String, version: ReleaseVersion, way: Way) = "$model: ${if (version.number > 0) "бета ${version.number}" else "$version"}" + if (way == Way.LIVE) ", $liveOnly" else ""
        override val liveOnly = "только Lumen OS Live"
        override val forAll = "Что нового"
        override fun only(models: String) = "Новое для $models"
        override fun allBut(models: String) = "Новое для всех, кроме $models"
        override val get = "Lumen OS уже установлена: «Обновление Lumen OS» в настройках, для беты с переключателем «Бета». Данные сохраняются. Lumen OS Live: откройте приложение, оно само предложит новую версию."
        override fun wave(address: String) = "Версии с файлами и инструкциями: $address"
        override val forSome = "Новое для части проекторов"
        override fun firstOf(models: String) = "Первая бета для $models. Что внутри"
        override val versions = "Версии"
        override val columns = listOf("Проектор", "Версия", "Образ для Lumen OS Live", "Инструкция")
        override val megabytes = "МБ"
        override val how = "Как получить"
    };

    /** Between the last two of several things. */
    abstract val or: String
    abstract fun title(beta: Int, model: String, way: Way): String
    abstract val update: String
    abstract fun starts(stocks: String): String
    abstract fun installs(stocks: String): String
    abstract val liveAlone: String
    abstract fun app(address: String): String
    abstract fun newSince(last: ReleaseVersion): String
    abstract val first: String
    abstract val inside: List<String>
    abstract val tested: String
    abstract fun guide(address: String): String
    abstract fun version(version: ReleaseVersion): String
    /** The last words for the updater. */
    abstract val whole: String
    // For the announcement of a whole wave, and for its page.
    abstract fun announced(betas: Boolean): String
    abstract fun row(model: String, version: ReleaseVersion, way: Way): String
    abstract val liveOnly: String
    abstract val forAll: String
    abstract fun only(models: String): String
    abstract fun allBut(models: String): String
    /** How somebody gets it. */
    abstract val get: String
    /** Where the page of the wave is. */
    abstract fun wave(address: String): String
    // For the page alone: its titles, and the table of the versions.
    abstract val forSome: String
    abstract fun firstOf(models: String): String
    abstract val versions: String
    abstract val columns: List<String>
    abstract val megabytes: String
    abstract val how: String
}
