package com.example.hesabdar

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = DatabaseHelper.getInstance(this)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(
                    colorScheme = lightColorScheme(
                        primary = Color(0xFF1E3A8A),
                        secondary = Color(0xFF0284C7),
                        background = Color(0xFFF1F5F9),
                        surface = Color.White
                    )
                ) {
                    AccountantAppScreen(db)
                }
            }
        }
    }
}

val categoriesList = listOf(
    "خرید روزانه", "خوراک و رستوران", "رفت‌وآمد", "قبوض و اجاره",
    "درمان و سلامت", "انتقال وجه", "درآمد / واریزی", "سایر"
)

@Composable
fun AccountantAppScreen(db: DatabaseHelper) {
    val context = LocalContext.current
    val transactions by db.transactions.collectAsState()
    var isToman by remember { mutableStateOf(true) }
    var selectedFilter by remember { mutableStateOf("ALL") }
    var showAddDialog by remember { mutableStateOf(false) }
    var selectedTransaction by remember { mutableStateOf<TransactionItem?>(null) }

    var hasSmsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        hasSmsPermission = perms.values.all { it }
        if (hasSmsPermission) Toast.makeText(context, "دریافت خودکار پیامک فعال شد!", Toast.LENGTH_SHORT).show()
    }

    val totalIncome = remember(transactions) { transactions.filter { it.type == "INCOME" }.sumOf { it.amount } }
    val totalExpense = remember(transactions) { transactions.filter { it.type == "EXPENSE" }.sumOf { it.amount } }
    val netBalance = totalIncome - totalExpense

    val filteredList = remember(transactions, selectedFilter) {
        when (selectedFilter) {
            "INCOME" -> transactions.filter { it.type == "INCOME" }
            "EXPENSE" -> transactions.filter { it.type == "EXPENSE" }
            else -> transactions
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White
            ) { Text("+ ثبت تراکنش دستی", fontWeight = FontWeight.Bold) }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            Surface(color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("حسابدار هوشمند من", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier.clickable { isToman = !isToman }
                    ) {
                        Text(
                            text = if (isToman) "نمایش: تومان" else "نمایش: ریال",
                            color = Color.White, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 88.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { SummaryDashboardCard(netBalance, totalIncome, totalExpense, isToman) }

                item {
                    if (!hasSmsPermission) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text("دسترسی پیامک فعال نیست", fontWeight = FontWeight.Bold, color = Color(0xFF92400E))
                                Text("برای ثبت خودکار پیامک‌های بانکی، دسترسی خواندن پیامک را تایید کنید.", fontSize = 13.sp, color = Color(0xFF78350F), modifier = Modifier.padding(vertical = 6.dp))
                                Button(
                                    onClick = { permissionLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706))
                                ) { Text("فعالسازی دریافت خودکار پیامک") }
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                val count = db.importInboxSms(context)
                                val msg = if (count > 0) "$count تراکنش جدید از پیامک‌ها اضافه شد!" else "پیامک بانکی جدیدی یافت نشد."
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("اسکن و ثبت پیامک‌های بانکی قبلی گوشی") }
                    }
                }

                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterPill("همه (${transactions.size.toString().toPersianDigits()})", selectedFilter == "ALL") { selectedFilter = "ALL" }
                        FilterPill("واریزی‌ها", selectedFilter == "INCOME") { selectedFilter = "INCOME" }
                        FilterPill("برداشتی‌ها", selectedFilter == "EXPENSE") { selectedFilter = "EXPENSE" }
                    }
                }

                if (filteredList.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                            Text("هنوز تراکنشی ثبت نشده است.\nبا رسیدن پیامک بانکی، خودکار اینجا ثبت می‌شود!", color = Color.Gray, fontSize = 14.sp)
                        }
                    }
                } else {
                    items(filteredList, key = { it.id }) { item ->
                        TransactionRowCard(item, isToman) { selectedTransaction = item }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        ManualTransactionDialog(isToman, { showAddDialog = false }) { amountRial, type, category, note ->
            val now = System.currentTimeMillis()
            db.insertTransaction(
                TransactionItem(
                    amount = amountRial, type = type, bankName = "ثبت دستی", balance = null,
                    category = category, timestamp = now,
                    rawMessage = note.ifBlank { "ثبت شده به صورت دستی" },
                    uniqueHash = "manual_${now}_$amountRial"
                )
            )
            showAddDialog = false
        }
    }

    selectedTransaction?.let { tx ->
        TransactionDetailDialog(
            item = tx, isToman = isToman, onDismiss = { selectedTransaction = null },
            onCategoryChange = { db.updateCategory(tx.id, it); selectedTransaction = null },
            onDelete = { db.deleteTransaction(tx.id); selectedTransaction = null }
        )
    }
}

@Composable
fun SummaryDashboardCard(netBalance: Long, totalIncome: Long, totalExpense: Long, isToman: Boolean) {
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text("تراز کل (درآمد منهای هزینه)", color = Color(0xFF94A3B8), fontSize = 13.sp)
            Spacer(modifier = Modifier.height(4.dp))
            val sign = if (netBalance < 0) "- " else ""
            Text(sign + kotlin.math.abs(netBalance).formatMoney(isToman), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("↙ مجموع واریزی", color = Color(0xFF4ADE80), fontSize = 12.sp)
                    Text(totalIncome.formatMoney(isToman), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("↗ مجموع برداشتی", color = Color(0xFFF87171), fontSize = 12.sp)
                    Text(totalExpense.formatMoney(isToman), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
fun FilterPill(title: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primary else Color.White,
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            text = title, color = if (selected) Color.White else Color(0xFF475569),
            fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
fun TransactionRowCard(item: TransactionItem, isToman: Boolean, onClick: () -> Unit) {
    val isIncome = item.type == "INCOME"
    val accentColor = if (isIncome) Color(0xFF16A34A) else Color(0xFFDC2626)
    val badgeBg = if (isIncome) Color(0xFFDCFCE7) else Color(0xFFFEE2E2)

    Card(
        shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(44.dp).clip(CircleShape).background(badgeBg), contentAlignment = Alignment.Center) {
                Text(if (isIncome) "↙" else "↗", color = accentColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("${item.bankName} • ${item.category}", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF1E293B), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(modifier = Modifier.height(4.dp))
                Text(JalaliDateUtils.formatTimestamp(item.timestamp), fontSize = 12.sp, color = Color(0xFF64748B))
                if (item.balance != null) Text("مانده: ${item.balance.formatMoney(isToman)}", fontSize = 11.sp, color = Color(0xFF94A3B8))
            }
            Text((if (isIncome) "+ " else "- ") + item.amount.formatMoney(isToman), color = accentColor, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
fun ManualTransactionDialog(isToman: Boolean, onDismiss: () -> Unit, onSave: (Long, String, String, String) -> Unit) {
    var amountInput by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("EXPENSE") }
    var category by remember { mutableStateOf(categoriesList.first()) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ثبت تراکنش جدید", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterPill("برداشت (هزینه)", type == "EXPENSE") { type = "EXPENSE" }
                    FilterPill("واریز (درآمد)", type == "INCOME") { type = "INCOME" }
                }
                OutlinedTextField(
                    value = amountInput, onValueChange = { amountInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text(if (isToman) "مبلغ (به تومان)" else "مبلغ (به ریال)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Text("دسته‌بندی:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categoriesList) { cat -> FilterPill(cat, category == cat) { category = cat } }
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("توضیحات (اختیاری)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                val rawVal = amountInput.toLongOrNull() ?: 0L
                if (rawVal > 0) onSave(if (isToman) rawVal * 10 else rawVal, type, category, note)
            }) { Text("ذخیره") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } }
    )
}

@Composable
fun TransactionDetailDialog(item: TransactionItem, isToman: Boolean, onDismiss: () -> Unit, onCategoryChange: (String) -> Unit, onDelete: () -> Unit) {
    var selectedCat by remember { mutableStateOf(item.category) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${item.bankName} (${item.amount.formatMoney(isToman)})", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("تغییر دسته‌بندی:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categoriesList) { cat -> FilterPill(cat, selectedCat == cat) { selectedCat = cat } }
                }
                Text("متن پیامک / توضیحات:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Surface(color = Color(0xFFF1F5F9), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(item.rawMessage, fontSize = 13.sp, color = Color(0xFF334155), modifier = Modifier.padding(10.dp))
                }
            }
        },
        confirmButton = { Button(onClick = { onCategoryChange(selectedCat) }) { Text("ذخیره دسته‌بندی") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFDC2626))) { Text("حذف تراکنش") }
                TextButton(onClick = onDismiss) { Text("بستن") }
            }
        }
    )
}
