package com.yunlu.kongjian.core.util

import android.content.Context
import android.text.format.Formatter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dateTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

/** Format a file size (bytes) using the system's locale-aware formatter. */
fun formatFileSize(context: Context, bytes: Long): String =
    Formatter.formatFileSize(context, bytes.coerceAtLeast(0L))

/**
 * Format a size that may be unreadable. A non-positive value means "we could
 * not measure it" rather than "zero bytes", so render `--` instead of a fake
 * 0 B. Use this wherever storage stats are permission-gated.
 */
fun formatSizeOrUnknown(context: Context, bytes: Long): String =
    if (bytes > 0L) Formatter.formatFileSize(context, bytes) else "--"

/**
 * Format an epoch timestamp. Values at or before the epoch, or older than a
 * real install (early 2010s), are treated as missing and shown as 未知 — a
 * bogus 1970 date is worse than no date.
 */
fun formatDateTime(time: Long): String =
    if (time <= 0L || time < REALISTIC_EPOCH_FLOOR) "未知" else dateTimeFormat.format(Date(time))

/** Any timestamp before this is a system/zero sentinel, not a real install time. */
private const val REALISTIC_EPOCH_FLOOR = 1_000_000_000_000L
