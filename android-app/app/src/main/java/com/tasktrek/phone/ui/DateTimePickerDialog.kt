package com.tasktrek.phone.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.widget.DatePicker
import android.widget.TimePicker
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.*

@Composable
fun DateTimePickerDialog(
    onDismissRequest: () -> Unit,
    onDateTimeSelected: (Long) -> Unit,
    initialTime: Long? = null
) {
    val context = LocalContext.current
    val calendar = remember { Calendar.getInstance() }

    // Устанавливаем начальное время: либо переданное, либо текущее + 1 час
    LaunchedEffect(initialTime) {
        if (initialTime != null) {
            calendar.timeInMillis = initialTime
        } else {
            calendar.add(Calendar.HOUR_OF_DAY, 1)
        }
    }

    var selectedDate by remember { mutableStateOf(calendar.timeInMillis) }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Установить напоминание") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Выберите дату и время",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Button(
                        onClick = {
                            val now = Calendar.getInstance()
                            DatePickerDialog(
                                context,
                                { _: DatePicker, year: Int, month: Int, dayOfMonth: Int ->
                                    val cal = Calendar.getInstance().apply {
                                        set(Calendar.YEAR, year)
                                        set(Calendar.MONTH, month)
                                        set(Calendar.DAY_OF_MONTH, dayOfMonth)
                                        set(Calendar.HOUR_OF_DAY, calendar.get(Calendar.HOUR_OF_DAY))
                                        set(Calendar.MINUTE, calendar.get(Calendar.MINUTE))
                                    }
                                    selectedDate = cal.timeInMillis
                                },
                                calendar.get(Calendar.YEAR),
                                calendar.get(Calendar.MONTH),
                                calendar.get(Calendar.DAY_OF_MONTH)
                            ).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CalendarToday, contentDescription = "Дата")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Дата")
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = selectedDate }
                            TimePickerDialog(
                                context,
                                { _: TimePicker, hourOfDay: Int, minute: Int ->
                                    val cal2 = Calendar.getInstance().apply {
                                        timeInMillis = selectedDate
                                        set(Calendar.HOUR_OF_DAY, hourOfDay)
                                        set(Calendar.MINUTE, minute)
                                        set(Calendar.SECOND, 0)
                                        set(Calendar.MILLISECOND, 0)
                                    }
                                    selectedDate = cal2.timeInMillis
                                },
                                cal.get(Calendar.HOUR_OF_DAY),
                                cal.get(Calendar.MINUTE),
                                true
                            ).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Schedule, contentDescription = "Время")
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Время")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                val dateFormat = android.text.format.DateFormat.getDateFormat(context)
                val timeFormat = android.text.format.DateFormat.getTimeFormat(context)
                Text(
                    text = "Выбрано: ${dateFormat.format(selectedDate)} ${timeFormat.format(selectedDate)}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDateTimeSelected(selectedDate)
                    onDismissRequest()
                },
                enabled = selectedDate > System.currentTimeMillis()
            ) {
                Text("Установить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Отмена")
            }
        }
    )
}