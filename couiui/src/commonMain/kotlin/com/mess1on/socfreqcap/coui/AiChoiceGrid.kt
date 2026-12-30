// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap.coui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.TextButton

@Composable
fun AiChoiceGrid(labels:List<String>,current:Int,enabled:Boolean,tap:(Int)->Unit){
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp).padding(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        labels.indices.chunked(2).forEach { ids ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ids.forEach { i->
                    TextButton(text=localized(labels[i]),onClick={tap(i)},enabled=enabled,maxLines=2,
                        modifier=Modifier.weight(1f).heightIn(min=48.dp).semantics { selected=i==current },
                        colors=if(i==current)ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors())
                }
            }
        }
    }
}
