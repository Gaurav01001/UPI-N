package com.example.upivoice.data

// DeduplicationDao — Database operations for dedup records: check by key or package+amount, upsert, cleanup expired.

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.upivoice.domain.DeduplicationRecord

@Dao
interface DeduplicationDao {

    @Query(
        "SELECT EXISTS(" +
            "SELECT 1 FROM dedup_records " +
            "WHERE keyHash = :keyHash AND timestamp >= :minTimestamp" +
            ")",
    )
    suspend fun existsByKeyHashSince(keyHash: String, minTimestamp: Long): Boolean

    @Query(
        "SELECT EXISTS(" +
            "SELECT 1 FROM dedup_records " +
            "WHERE sourcePackage = :sourcePackage " +
            "AND amountPaise = :amountPaise " +
            "AND timestamp >= :minTimestamp" +
            ")",
    )
    suspend fun existsByPackageAndAmountSince(
        sourcePackage: String,
        amountPaise: Long,
        minTimestamp: Long,
    ): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: DeduplicationRecord)

    @Query("DELETE FROM dedup_records WHERE timestamp < :cutoffMillis")
    suspend fun purgeOlderThan(cutoffMillis: Long): Int
}
