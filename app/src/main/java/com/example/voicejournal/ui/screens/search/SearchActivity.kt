package com.example.voicejournal.ui.screens.search

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.example.voicejournal.di.Injector
import com.example.voicejournal.ui.theme.VoicejournalTheme

class SearchActivity : ComponentActivity() {
    private val viewModel: SearchViewModel by viewModels {
        val repository = Injector.provideJournalRepository(applicationContext)
        val settingsRepository = Injector.provideSettingsRepository(applicationContext)
        val defaultArgs = intent?.getStringExtra(EXTRA_INITIAL_QUERY)
            ?.takeIf { it.isNotBlank() }
            ?.let { query ->
                Bundle().apply {
                    putString(SearchViewModel.SEARCH_QUERY_KEY, query)
                    putString(SearchViewModel.SUBMITTED_QUERY_KEY, query)
                }
            }
        SearchViewModelFactory(
            owner = this,
            repository = repository,
            settingsRepository = settingsRepository,
            descriptionGenerator = Injector.provideGeminiDescriptionGenerator(),
            defaultArgs = defaultArgs
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VoicejournalTheme {
                SearchScreen(
                    viewModel = viewModel,
                    onNavigateUp = { finish() }
                )
            }
        }
    }

    companion object {
        const val EXTRA_INITIAL_QUERY = "extra_initial_query"

        fun newIntent(context: Context, initialQuery: String? = null): Intent {
            return Intent(context, SearchActivity::class.java).apply {
                if (!initialQuery.isNullOrBlank()) {
                    putExtra(EXTRA_INITIAL_QUERY, initialQuery)
                }
            }
        }
    }
}
