package dosezy.adherence.edge

import kotlin.math.exp

/**
 * Zero-dependency reference scorer for the Dosezy adherence risk model.
 *
 * Implements exactly the same arithmetic as `adherence.edge_model` in Python
 * (logistic regression + Platt scaling, averaged over ensemble members), so a
 * phone can score offline and get the same result as the server.
 *
 * Input is a feature vector in [AdherenceEdgeWeights.FEATURE_COLUMNS] order.
 * Nothing here uses the network, files, or Android APIs.
 */
class EdgeMember(
    val mean: DoubleArray,
    val scale: DoubleArray,
    val coef: DoubleArray,
    val intercept: Double,
    val plattA: Double,
    val plattB: Double
)

object AdherenceEdgeScorer {
    const val LOW_MAX = 0.3   // below this: Low
    const val HIGH_MIN = 0.7  // above this: High; 0.3..0.7 inclusive is Moderate

    /** Numerically stable logistic function (same formula as the Python scorer). */
    private fun sigmoid(x: Double): Double =
        if (x >= 0.0) {
            1.0 / (1.0 + exp(-x))
        } else {
            val e = exp(x)
            e / (1.0 + e)
        }

    fun probability(
        features: DoubleArray,
        members: List<EdgeMember> = AdherenceEdgeWeights.MEMBERS
    ): Double {
        require(members.isNotEmpty()) { "model has no members" }
        require(features.size == members[0].coef.size) { "feature vector has the wrong length" }
        var total = 0.0
        for (m in members) {
            var z = m.intercept
            for (i in features.indices) {
                z += m.coef[i] * ((features[i] - m.mean[i]) / m.scale[i])
            }
            total += sigmoid(-(m.plattA * z + m.plattB))
        }
        return total / members.size
    }

    fun tier(probability: Double): String {
        require(!probability.isNaN() && probability >= 0.0 && probability <= 1.0) {
            "probability must be within [0, 1]"
        }
        return when {
            probability < LOW_MAX -> "Low"
            probability > HIGH_MIN -> "High"
            else -> "Moderate"
        }
    }
}
