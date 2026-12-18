package com.github.catlina.ui.profile

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.SvgIcon

/** 编辑个人资料（PATCH /user：昵称 / 简介 / 公司 / 所在地 / 博客）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditScreen(
    name: String,
    onNameChange: (String) -> Unit,
    bio: String,
    onBioChange: (String) -> Unit,
    company: String,
    onCompanyChange: (String) -> Unit,
    location: String,
    onLocationChange: (String) -> Unit,
    blog: String,
    onBlogChange: (String) -> Unit,
    saving: Boolean,
    error: String?,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("编辑资料") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        SvgIcon(name = "arrow-left", contentDescription = "返回")
                    }
                },
            )
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            MetaText("修改会同步到 GitHub 个人资料（需要 Token 具备 user scope）")
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("昵称（name）") },
                singleLine = true,
                enabled = !saving,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = bio,
                onValueChange = onBioChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("简介（bio）") },
                minLines = 3,
                enabled = !saving,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = company,
                onValueChange = onCompanyChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("公司（company）") },
                singleLine = true,
                enabled = !saving,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = location,
                onValueChange = onLocationChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("所在地（location）") },
                singleLine = true,
                enabled = !saving,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = blog,
                onValueChange = onBlogChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("博客（blog）") },
                singleLine = true,
                enabled = !saving,
            )
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = onSave, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                if (saving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (saving) "保存中…" else "保存")
            }
        }
    }
}

/** 编辑资料路由：用当前登录用户资料预填；保存成功后更新 profile 并返回。 */
@Composable
fun ProfileEditRoute(viewModel: AppViewModel, navController: NavHostController) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var inited by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var company by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var blog by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(profile.data?.login) {
        val user = profile.data ?: return@LaunchedEffect
        if (!inited) {
            name = user.name.orEmpty()
            bio = user.bio.orEmpty()
            company = user.company.orEmpty()
            location = user.location.orEmpty()
            blog = user.blog.orEmpty()
            inited = true
        }
    }

    ProfileEditScreen(
        name = name,
        onNameChange = { name = it },
        bio = bio,
        onBioChange = { bio = it },
        company = company,
        onCompanyChange = { company = it },
        location = location,
        onLocationChange = { location = it },
        blog = blog,
        onBlogChange = { blog = it },
        saving = saving,
        error = error,
        onSave = {
            if (!saving) {
                saving = true
                error = null
                viewModel.updateUser(name, bio, company, location, blog) { updated, err ->
                    saving = false
                    if (updated != null) {
                        Toast.makeText(context, "资料已保存", Toast.LENGTH_SHORT).show()
                        navController.popBackStack()
                    } else {
                        error = err ?: "保存失败"
                    }
                }
            }
        },
        onBack = { navController.popBackStack() },
    )
}
