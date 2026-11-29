package ru.redpillcloud.redshift.model

data class Subscription(
    val id: String,
    val name: String,
    val url: String,
    val serverCount: Int,
    val status: String,
    val lastUpdated: String,
    val expiryDays: Int,
    val expiryTimestamp: Long = 0,
    val usedTraffic: Long = 0,
    val totalTraffic: Long = 0
)
