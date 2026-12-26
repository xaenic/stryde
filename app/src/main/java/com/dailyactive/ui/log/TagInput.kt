package com.dailyactive.ui.log

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.normalizeTag
import com.dailyactive.domain.normalizeTags
import com.dailyactive.domain.suggestTags
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn

/**
 * Chips for the chosen tags, a field to add more (comma or Done commits), and suggestions from
 * tags already used, best match first.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagInput(tags: List<String>, known: List<String>, onChange: (List<String>) -> Unit, modifier: Modifier = Modifier) {
    var draft by rememberSaveable { mutableStateOf("") }
    fun commit(text: String) {
        val added = normalizeTags(tags + text.split(','))
        if (added != tags) onChange(added)
        draft = ""
    }

    Column(modifier.fillMaxWidth()) {
        if (tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEach { tag ->
                    Row(
                        Modifier.scaleUp("tag-$tag").clip(CircleShape).background(DA.volt.copy(alpha = 0.14f))
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("#$tag", style = MaterialTheme.typography.labelLarge, color = DA.volt)
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            Icons.Rounded.Close, stringResource(R.string.log_remove_tag, tag), tint = DA.volt,
                            modifier = Modifier.size(24.dp).clip(CircleShape).clickable { onChange(tags - tag) }.padding(4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        OutlinedTextField(
            draft,
            { v -> if (',' in v) commit(v) else draft = v },
            placeholder = { Text(stringResource(R.string.log_tag_hint)) },
            singleLine = true,
            trailingIcon = {
                if (normalizeTag(draft).isNotEmpty()) IconButton({ commit(draft) }) { Icon(Icons.Rounded.Add, stringResource(R.string.log_add_tag), tint = DA.volt) }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit(draft) }),
            modifier = Modifier.fillMaxWidth(),
        )
        val suggestions = suggestTags(known, draft, tags)
        if (suggestions.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.slideIn("tag-suggestions")) {
                items(suggestions, key = { it }) { s ->
                    Text(
                        "#$s", style = MaterialTheme.typography.labelLarge, color = DA.text2,
                        modifier = Modifier.clip(CircleShape).background(DA.surface2)
                            .clickable { commit(s) }.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}
