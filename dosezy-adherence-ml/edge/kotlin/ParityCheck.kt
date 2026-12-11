package dosezy.adherence.edge

import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * Compares this Kotlin scorer with the Python/scikit-learn results stored in
 * ParityVectors.kt (generated). Exits with a non-zero code on any mismatch.
 */
fun main() {
    val tolerance = 1e-9
    var failures = 0
    var worst = 0.0

    for (case in ParityVectors.CASES) {
        val p = AdherenceEdgeScorer.probability(case.features)
        val diff = abs(p - case.expectedProbability)
        if (diff > worst) worst = diff
        val tier = AdherenceEdgeScorer.tier(p)
        if (diff > tolerance || tier != case.expectedTier) {
            failures++
            println("MISMATCH ${case.name}: kotlin=$p/$tier python=${case.expectedProbability}/${case.expectedTier}")
        }
    }
    for ((probability, expectedTier) in ParityVectors.TIER_PROBES) {
        val tier = AdherenceEdgeScorer.tier(probability)
        if (tier != expectedTier) {
            failures++
            println("TIER MISMATCH p=$probability: kotlin=$tier python=$expectedTier")
        }
    }
    // Invalid probabilities must be rejected, like risk_tier() in Python.
    for (bad in listOf(Double.NaN, -0.01, 1.01)) {
        val rejected = try { AdherenceEdgeScorer.tier(bad); false } catch (e: IllegalArgumentException) { true }
        if (!rejected) { failures++; println("accepted invalid probability $bad") }
    }

    println("cases=${ParityVectors.CASES.size} tierProbes=${ParityVectors.TIER_PROBES.size} " +
        "maxAbsDiff=$worst failures=$failures")
    if (failures > 0) exitProcess(1)
    println("KOTLIN PARITY OK")
}
