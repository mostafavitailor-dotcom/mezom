package ir.mostafavi.sewing.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Single durable archive document; embedded image data is included in database backups. */
@Entity(tableName = "pattern_archive_state")
data class PatternArchiveState(
    @PrimaryKey val id: Int = 1,
    val dataJson: String,
    val updatedAt: Long = System.currentTimeMillis()
)
