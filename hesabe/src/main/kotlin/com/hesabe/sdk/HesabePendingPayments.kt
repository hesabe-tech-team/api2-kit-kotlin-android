package com.hesabe.sdk

import android.content.Context
import android.content.SharedPreferences

/**
 * A payment that was started on this device and whose end the app never saw.
 *
 * @property startedAt milliseconds since 1970, as `System.currentTimeMillis()` counts them.
 */
public data class PendingPayment(
    val token: String,
    val environment: HesabeEnvironment,
    val startedAt: Long = System.currentTimeMillis(),
)

/**
 * The session tokens of payments in flight, kept across launches.
 *
 * Hesabe has no idempotency keys, and a customer can pay in a banking app and never come
 * back. So a token is written here before the payment page opens and removed only when
 * Hesabe reports the payment paid, failed or never attempted. What is left is settled by
 * [HesabeClient.recoverPayments] at the next launch.
 *
 * Every call reads or writes a small preferences file. Call them off the main thread.
 */
public object HesabePendingPayments {
    private const val FILE = "com.hesabe.sdk"
    private const val KEY = "pendingPayments"
    private const val WEEK = 7L * 24 * 60 * 60 * 1000

    /** The SDK's own preferences file, private to the app. */
    internal fun store(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Payments still waiting for an outcome, oldest first. */
    public fun all(context: Context): List<PendingPayment> = all(store(context))

    /** Payments still waiting for an outcome, oldest first. */
    @Synchronized
    public fun all(store: SharedPreferences): List<PendingPayment> {
        val saved = store.getString(KEY, null) ?: return emptyList()
        val entries = JSONValue.parseOrNull(saved)?.arrayOrNull ?: return emptyList()
        return entries.mapNotNull(::decode).sortedBy { it.startedAt }
    }

    /** Forgets a payment whose outcome is known. */
    public fun resolve(token: String, context: Context): Unit = resolve(token, store(context))

    /** Forgets a payment whose outcome is known. */
    @Synchronized
    public fun resolve(token: String, store: SharedPreferences) {
        write(all(store).filter { it.token != token }, store)
    }

    /**
     * Drops payments older than [olderThan] milliseconds, a week by default: a session
     * does not stay payable for ever.
     */
    public fun prune(context: Context, olderThan: Long = WEEK): Unit = prune(store(context), olderThan)

    /**
     * Drops payments older than [olderThan] milliseconds, a week by default: a session
     * does not stay payable for ever.
     */
    @Synchronized
    public fun prune(store: SharedPreferences, olderThan: Long = WEEK) {
        val cutoff = System.currentTimeMillis() - olderThan
        write(all(store).filter { it.startedAt > cutoff }, store)
    }

    /** Writes a payment down before its page opens. The checkout sheet calls it. */
    @InternalHesabeApi
    public fun track(payment: PendingPayment, context: Context): Unit = track(payment, store(context))

    /** Writes a payment down before its page opens. The checkout sheet calls it. */
    @InternalHesabeApi
    @Synchronized
    public fun track(payment: PendingPayment, store: SharedPreferences) {
        val pending = all(store)
        if (pending.any { it.token == payment.token }) return
        write(pending + payment, store)
    }

    private fun write(pending: List<PendingPayment>, store: SharedPreferences) {
        val entries = pending.map { payment ->
            JSONValue.Object(
                linkedMapOf(
                    "token" to JSONValue.Text(payment.token),
                    "environment" to JSONValue.Text(payment.environment.name),
                    "startedAt" to JSONValue.Number(payment.startedAt.toString()),
                ))
        }
        // commit, not apply: the token has to be on disk before money can move.
        store.edit().putString(KEY, JSONValue.Array(entries).compact).commit()
    }

    private fun decode(entry: JSONValue): PendingPayment? {
        val fields = entry.objectOrNull ?: return null
        val token = (fields["token"] as? JSONValue.Text)?.value ?: return null
        val name = (fields["environment"] as? JSONValue.Text)?.value
        val environment = HesabeEnvironment.entries.firstOrNull { it.name == name } ?: return null
        val startedAt = (fields["startedAt"] as? JSONValue.Number)?.text?.toLongOrNull() ?: return null
        return PendingPayment(token, environment, startedAt)
    }
}

/**
 * Marks what the SDK's own modules share with each other. It is not for apps, and it may
 * change in any release.
 */
@RequiresOptIn(message = "This is for the Hesabe SDK's own modules and may change in any release.")
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.PROPERTY)
public annotation class InternalHesabeApi
