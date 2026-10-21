package top.cyixlq.cymusic.ui.home

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.widget.PlayListSheet
import top.cyixlq.cymusic.ui.widget.PlayerCard

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
) {
    val viewModel = viewModel(HomeViewModel::class.java)
    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val backgroundColor = MaterialTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                modifier = modifier.fillMaxWidth(),
                title = {
                    HomeToolbarTitle(isNewSongsPage = pagerState.currentPage == 0)
                },
                actions = {
                    IconButton(
                        onClick = {
                            LocalNavController.get()?.add(Route.Search)
                        }
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.search),
                            contentDescription = stringResource(R.string.search)
                        )
                    }
                }
            )
        },
        bottomBar = {
            Column {
                PlayerCard(backdrop = backdrop)
                NavigationBar(
                    modifier = modifier.fillMaxWidth(),
                ) {
                    NavigationBarItem(
                        selected = pagerState.currentPage == 0,
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.outline_fiber_new_24),
                                contentDescription = stringResource(R.string.new_songs)
                            )
                        },
                        label = {
                            Text(stringResource(R.string.new_songs))
                        },
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(0) }
                        }
                    )
                    NavigationBarItem(
                        selected = pagerState.currentPage == 1,
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.outline_local_fire_department_24),
                                contentDescription = stringResource(R.string.hot_songs)
                            )
                        },
                        label = {
                            Text(stringResource(R.string.hot_songs))
                        },
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(1) }
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        val contentPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding())
        HorizontalPager(
            state = pagerState,
            key = { it },
            modifier = modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    start = innerPadding.calculateLeftPadding(LayoutDirection.Ltr),
                    end = innerPadding.calculateRightPadding(LayoutDirection.Ltr)
                )
        ) {
            when (it) {
                0 -> NewSongsPage(
                    homeViewModel = viewModel,
                    contentPadding = contentPadding
                )
                1 -> HotSongsPage(
                    homeViewModel = viewModel,
                    contentPadding = contentPadding
                )
            }
        }
    }
}

@Composable
internal fun HomeToolbarTitle(isNewSongsPage: Boolean) {
    Column {
        Text(
            text = stringResource(
                if (isNewSongsPage) R.string.home_new_songs_title
                else R.string.home_hot_songs_title
            ),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = stringResource(
                if (isNewSongsPage) R.string.home_new_songs_description
                else R.string.home_hot_songs_description
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}