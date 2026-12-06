package app.lanes.android.update

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Ed25519 signature check (RFC 8032 §5.1.7), verify only. Android has no Ed25519 before API 33, and one check per
 * update does not need a fast library: this is the RFC's reference math on BigInteger. The message is streamed into
 * SHA-512, so a large APK never sits in memory twice.
 */
object Ed25519 {
    private val TWO = BigInteger.valueOf(2)
    private val p = TWO.pow(255) - BigInteger.valueOf(19)
    private val q = TWO.pow(252) + BigInteger("27742317777372353535851937790883648493")
    private val d = BigInteger.valueOf(-121665).multiply(inv(BigInteger.valueOf(121666))).mod(p)
    private val sqrtM1 = TWO.modPow((p - BigInteger.ONE).divide(BigInteger.valueOf(4)), p)
    private val G: Array<BigInteger> = run {
        val y = BigInteger.valueOf(4).multiply(inv(BigInteger.valueOf(5))).mod(p)
        val x = recoverX(y, 0)!!
        arrayOf(x, y, BigInteger.ONE, x.multiply(y).mod(p))
    }

    private fun inv(x: BigInteger) = x.modPow(p - TWO, p)

    private fun add(P: Array<BigInteger>, Q: Array<BigInteger>): Array<BigInteger> {
        val a = (P[1] - P[0]).multiply(Q[1] - Q[0]).mod(p)
        val b = (P[1] + P[0]).multiply(Q[1] + Q[0]).mod(p)
        val c = P[3].multiply(TWO).multiply(d).multiply(Q[3]).mod(p)
        val dd = P[2].multiply(TWO).multiply(Q[2]).mod(p)
        val e = b - a; val f = dd - c; val g = dd + c; val h = b + a
        return arrayOf(e.multiply(f).mod(p), g.multiply(h).mod(p), f.multiply(g).mod(p), e.multiply(h).mod(p))
    }

    private fun mul(s0: BigInteger, P0: Array<BigInteger>): Array<BigInteger> {
        var s = s0; var P = P0
        var Q = arrayOf(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
        while (s.signum() > 0) {
            if (s.testBit(0)) Q = add(Q, P)
            P = add(P, P)
            s = s.shiftRight(1)
        }
        return Q
    }

    private fun same(P: Array<BigInteger>, Q: Array<BigInteger>) =
        (P[0].multiply(Q[2]) - Q[0].multiply(P[2])).mod(p).signum() == 0 &&
            (P[1].multiply(Q[2]) - Q[1].multiply(P[2])).mod(p).signum() == 0

    private fun recoverX(y: BigInteger, sign: Int): BigInteger? {
        if (y >= p) return null
        val x2 = (y.multiply(y) - BigInteger.ONE).multiply(inv(d.multiply(y).multiply(y) + BigInteger.ONE)).mod(p)
        if (x2.signum() == 0) return if (sign == 1) null else BigInteger.ZERO
        var x = x2.modPow((p + BigInteger.valueOf(3)).divide(BigInteger.valueOf(8)), p)
        if ((x.multiply(x) - x2).mod(p).signum() != 0) x = x.multiply(sqrtM1).mod(p)
        if ((x.multiply(x) - x2).mod(p).signum() != 0) return null
        if ((if (x.testBit(0)) 1 else 0) != sign) x = p - x
        return x
    }

    private fun le(b: ByteArray) = BigInteger(1, b.reversedArray())

    private fun decompress(s: ByteArray): Array<BigInteger>? {
        if (s.size != 32) return null
        var y = le(s)
        val sign = if (y.testBit(255)) 1 else 0
        y = y.clearBit(255)
        val x = recoverX(y, sign) ?: return null
        return arrayOf(x, y, BigInteger.ONE, x.multiply(y).mod(p))
    }

    /** [feed] writes the message into the digest (in parts if it likes). */
    fun verify(publicKey: ByteArray, signature: ByteArray, feed: (MessageDigest) -> Unit): Boolean = runCatching {
        if (publicKey.size != 32 || signature.size != 64) return false
        val A = decompress(publicKey) ?: return false
        val rs = signature.copyOfRange(0, 32)
        val R = decompress(rs) ?: return false
        val s = le(signature.copyOfRange(32, 64))
        if (s >= q) return false
        val md = MessageDigest.getInstance("SHA-512")
        md.update(rs); md.update(publicKey); feed(md)
        val h = le(md.digest()).mod(q)
        same(mul(s, G), add(R, mul(h, A)))
    }.getOrDefault(false)

    fun verify(publicKey: ByteArray, signature: ByteArray, message: ByteArray) = verify(publicKey, signature) { it.update(message) }
}
