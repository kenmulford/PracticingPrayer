package com.multithreadedllc.prayercards

import java.util.Locale

/**
 * A count shown without its unit, grouped as the `%,d` placeholders of `strings.xml` group it. [locale]
 * is the configuration's, so that the number and its spoken unit agree.
 */
internal fun groupedCount(count: Int, locale: Locale): String = "%,d".format(locale, count)
