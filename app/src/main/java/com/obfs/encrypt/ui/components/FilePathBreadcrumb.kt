package com.obfs.encrypt.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import android.os.Environment

@Composable
fun FilePathBreadcrumb(
    currentPath: String,
    onPathClick: (String) -> Unit,
    onHomeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val storageRoot = remember { Environment.getExternalStorageDirectory() }
    val pathParts = remember(currentPath, storageRoot) {
        val folders = generateSequence(File(currentPath)) { it.parentFile }
            .takeWhile { it.name.isNotEmpty() }
            .toList()
            .asReversed()
        val rootIndex = folders.indexOf(storageRoot)
        if (rootIndex >= 0) folders.drop(rootIndex) else folders
    }
    
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onHomeClick,
            modifier = Modifier.padding(horizontal = 2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Home,
                contentDescription = "Go to root",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(2.dp)
            )
        }
        
        pathParts.forEachIndexed { index, folder ->
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            
            val current = index == pathParts.lastIndex
            Text(
                text = if (folder == storageRoot) "Storage" else folder.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (current) Modifier else Modifier.clickable { onPathClick(folder.absolutePath) }
            )
        }
    }
}
