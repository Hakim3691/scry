package org.daemonlogic.scry.di

import android.content.Context
import org.daemonlogic.scry.data.db.AppDatabase
import org.daemonlogic.scry.data.repository.AlphaPulseRepository
import java.io.File

object ServiceLocator {
    @Volatile
    private var overridden: Graph? = null

    @Volatile
    private var production: Graph? = null

    class Graph(
        val database: AppDatabase,
        val repository: AlphaPulseRepository,
        val cacheDir: File?,
    )

    fun graph(context: Context): Graph {
        overridden?.let { return it }
        return production ?: synchronized(this) {
            production ?: buildProduction(context.applicationContext).also { production = it }
        }
    }

    fun overrideForTesting(graph: Graph) {
        synchronized(this) { overridden = graph }
    }

    fun reset() {
        synchronized(this) { overridden = null }
    }

    fun clearProduction() {
        synchronized(this) { production = null }
    }

    fun database(context: Context): AppDatabase = graph(context).database

    fun repository(context: Context): AlphaPulseRepository = graph(context).repository

    private fun buildProduction(appContext: Context): Graph {
        val database = AppDatabase.getDatabase(appContext)
        val repository = AlphaPulseRepository(database = database, cacheDir = appContext.cacheDir)
        return Graph(database, repository, appContext.cacheDir)
    }
}
