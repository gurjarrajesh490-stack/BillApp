package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.model.IndianMobileHelper

@Composable
fun CompleteBusinessProfileCard(
    initialFirmName: String,
    initialMobileNumber: String,
    busy: Boolean,
    onSave: (firmName: String, mobileNumber: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var firmName by remember(initialFirmName) { mutableStateOf(initialFirmName) }
    var mobileDigits by remember(initialMobileNumber) {
        mutableStateOf(IndianMobileHelper.extractTenDigits(initialMobileNumber))
    }

    val isFirmValid = firmName.trim().length >= 2
    val isMobileValid = mobileDigits.length == 10

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
        ),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().testTag("complete_business_profile_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Business,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(
                        text = "Complete Business Profile",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "व्यापार प्रोफ़ाइल पूरी करें — Add Firm Name & Mobile (+91)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = firmName,
                onValueChange = { firmName = it.take(150) },
                label = { Text("Firm / Company Name (फर्म का नाम) *") },
                placeholder = { Text("e.g., Shree Balaji Traders") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("quick_profile_firm_input"),
            )

            OutlinedTextField(
                value = mobileDigits,
                onValueChange = { raw ->
                    mobileDigits = raw.filter { it.isDigit() }.take(10)
                },
                label = { Text("Mobile Number (10-digit मोबाइल नंबर) *") },
                placeholder = { Text("98XXXXXXXX") },
                prefix = { Text("+91 ") },
                leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null, modifier = Modifier.size(18.dp)) },
                supportingText = {
                    Text(
                        text = if (mobileDigits.isEmpty() || isMobileValid) {
                            "10-digit Indian mobile number"
                        } else {
                            "Enter all 10 digits (${mobileDigits.length}/10)"
                        },
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("quick_profile_mobile_input"),
            )

            Button(
                onClick = { onSave(firmName.trim(), mobileDigits) },
                enabled = !busy && isFirmValid && isMobileValid,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("quick_profile_save_button"),
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (busy) "Saving..." else "Save Business Profile (सेव करें)")
            }
        }
    }
}
