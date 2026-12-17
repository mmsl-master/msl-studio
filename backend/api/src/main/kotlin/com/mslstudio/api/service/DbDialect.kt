package com.mslstudio.api.service

import org.springframework.stereotype.Component
import javax.sql.DataSource

@Component
class DbDialect(dataSource: DataSource) {
    val isPostgres: Boolean = dataSource.connection.use { conn ->
        conn.metaData.databaseProductName.contains("PostgreSQL", ignoreCase = true)
    }

    fun jsonParamExpr(): String = if (isPostgres) "CAST(? AS jsonb)" else "?"
}
