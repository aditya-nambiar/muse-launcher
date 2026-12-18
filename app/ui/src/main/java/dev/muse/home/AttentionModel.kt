package dev.muse.home

import android.content.Context
import java.util.Locale

internal enum class Attention { PASS, SUMMARY, DISCARD }

internal class AttentionModel(lines: Sequence<String>) {
    private val weights = lines.associate {
        val fields = it.split('\t')
        fields[0] to IntArray(3) { i -> fields[i+1].toInt() }
    }
    private val token = Regex("[a-z]+|[0-9]+")
    fun predict(text: String): Attention {
        val words = token.findAll(text.take(512).lowercase(Locale.ROOT)).map { it.value }.toList()
        val scores = IntArray(3)
        val features = words.toMutableSet()
        for (i in 1 until words.size) features.add(words[i-1]+"_"+words[i])
        for (f in features) {
            val w = weights[f] ?: continue
            for (i in scores.indices) scores[i] += w[i]
        }
        // Logit margins, not calibrated probabilities. Abstain toward the digest.
        return when {
            scores[0] >= 185 && scores[0]-maxOf(scores[1],scores[2]) >= 200 -> Attention.PASS
            scores[2] >= 144 && scores[2]-maxOf(scores[0],scores[1]) >= 170 -> Attention.DISCARD
            else -> Attention.SUMMARY
        }
    }
    companion object {
        fun load(ctx: Context) = ctx.assets.open("attention.tsv").bufferedReader().useLines { AttentionModel(it) }
    }
}
