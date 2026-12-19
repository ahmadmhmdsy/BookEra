package app.bookera.engines.common

object NaturalOrderComparator : Comparator<String> {

    override fun compare(a: String, b: String): Int {
        if (a == b) return 0
        var i = 0
        var j = 0
        val lenA = a.length
        val lenB = b.length

        while (i < lenA && j < lenB) {
            val charA = a[i]
            val charB = b[j]
            val digitA = charA in '0'..'9'
            val digitB = charB in '0'..'9'

            if (digitA && digitB) {
                val startA = i
                while (i < lenA && a[i] in '0'..'9') i++
                val startB = j
                while (j < lenB && b[j] in '0'..'9') j++

                val numCmp = compareNumericRuns(a, startA, i, b, startB, j)
                if (numCmp != 0) return numCmp
            } else {
                val lowerA = charA.lowercaseChar()
                val lowerB = charB.lowercaseChar()
                if (lowerA != lowerB) {
                    return lowerA.compareTo(lowerB)
                }
                i++
                j++
            }
        }

        val lengthCmp = lenA.compareTo(lenB)
        if (lengthCmp != 0) return lengthCmp
        return a.compareTo(b)
    }

    private fun compareNumericRuns(
        a: String,
        startA: Int,
        endA: Int,
        b: String,
        startB: Int,
        endB: Int
    ): Int {
        var nzA = startA
        while (nzA < endA && a[nzA] == '0') nzA++
        var nzB = startB
        while (nzB < endB && b[nzB] == '0') nzB++

        val sigLenA = endA - nzA
        val sigLenB = endB - nzB
        if (sigLenA != sigLenB) {
            return sigLenA.compareTo(sigLenB)
        }

        for (k in 0 until sigLenA) {
            val diff = a[nzA + k].compareTo(b[nzB + k])
            if (diff != 0) return diff
        }

        // Tie-break equal numeric values by fewer leading zeros (so "1" < "01")
        val rawLenA = endA - startA
        val rawLenB = endB - startB
        return rawLenA.compareTo(rawLenB)
    }
}
