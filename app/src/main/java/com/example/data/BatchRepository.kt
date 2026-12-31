package com.example.data

import com.example.modbus.RoastBatchRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class BatchRepository(private val dao: RoastBatchDao) {
    val batchesFlow: Flow<List<RoastBatchRecord>> = dao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    suspend fun saveBatch(record: RoastBatchRecord): Long {
        return dao.insert(RoastBatchEntity.fromDomain(record))
    }

    suspend fun deleteBatch(id: Long) {
        dao.deleteById(id)
    }
}
