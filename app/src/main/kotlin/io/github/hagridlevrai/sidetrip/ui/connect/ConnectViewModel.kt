package io.github.hagridlevrai.sidetrip.ui.connect

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hagridlevrai.sidetrip.Graph
import io.github.hagridlevrai.sidetrip.data.Account
import io.github.hagridlevrai.sidetrip.data.GitHubException
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

class ConnectViewModel(private val graph: Graph, canGoBack: Boolean) : ViewModel() {
    var state by mutableStateOf(ConnectState(repo = graph.settings.current.account?.repo.orEmpty(), canGoBack = canGoBack))
        private set

    fun repo(text: String) {
        state = state.copy(repo = text, problem = null)
    }

    fun token(text: String) {
        state = state.copy(token = text.trim(), problem = null)
    }

    fun connect(onDone: () -> Unit) {
        val repo = cleanRepo(state.repo)
        if (repo == null) {
            state = state.copy(problem = ConnectProblem.BAD_NAME)
            return
        }
        val candidate = Account(repo, state.token)
        state = state.copy(checking = true, problem = null)
        viewModelScope.launch {
            var login = ""
            val problem = check(candidate) { login = it }
            state = state.copy(checking = false, problem = problem)
            if (problem == null) {
                graph.connect(candidate.copy(login = login))
                onDone()
            }
        }
    }

    private suspend fun check(candidate: Account, onLogin: (String) -> Unit): ConnectProblem? = try {
        onLogin(graph.api.login(candidate))
        graph.api.repository(candidate)
        try {
            graph.api.canReadIssues(candidate)
            null
        } catch (e: GitHubException) {
            if (e.code == 403 || e.code == 404 || e.code == 410) ConnectProblem.NO_ISSUES else throw e
        }
    } catch (e: GitHubException) {
        when (e.code) {
            401 -> ConnectProblem.BAD_TOKEN
            403, 404 -> ConnectProblem.NO_ACCESS
            else -> ConnectProblem.UNKNOWN
        }
    } catch (_: IOException) {
        ConnectProblem.OFFLINE
    } catch (_: SerializationException) {
        ConnectProblem.UNKNOWN
    }
}
