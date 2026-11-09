package com.bit.repo

import com.bit.api.free.FreeModelCatalog
import com.bit.models.table_schema.Model
import com.bit.models.table_schema.ModelConfig
import com.bit.repo.ums.UmsConfigRepository
import com.bit.repo.ums.UmsModelRepository
import kotlinx.coroutines.flow.Flow

class ModelRepository(
    private val modelRepo: UmsModelRepository,
    private val configRepo: UmsConfigRepository
) {

    fun getAllModels(): Flow<List<Model>> = modelRepo.getAll()

    suspend fun getModelById(id: String): Model? {
        val freeDef = FreeModelCatalog.find(id)
        if (freeDef != null) {
            return FreeModelCatalog.toModel(freeDef)
        }
        return modelRepo.getById(id)
    }

    suspend fun insertModel(model: Model) = modelRepo.insert(model)

    suspend fun updateModel(model: Model) = modelRepo.update(model)

    suspend fun deleteModel(model: Model) = modelRepo.delete(model)

    suspend fun getConfigByModelId(modelId: String): ModelConfig? {
        val freeDef = FreeModelCatalog.find(modelId)
        if (freeDef != null) {
            return FreeModelCatalog.toModelConfig(freeDef)
        }
        return configRepo.getByModelId(modelId)
    }

    suspend fun insertConfig(config: ModelConfig) = configRepo.insert(config)

    suspend fun updateConfig(config: ModelConfig) = configRepo.update(config)

    suspend fun deleteConfig(config: ModelConfig) = configRepo.delete(config)
}
