package com.example.ui.credits

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.billing.BillingUiState
import com.example.billing.PlayBillingManager
import com.example.model.SubscriptionPlan
import com.example.ui.theme.*
import com.example.viewmodel.ImageToVideoViewModel

@Composable
fun PlansScreen(
    viewModel: ImageToVideoViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val state by viewModel.uiState.collectAsState()
    val accent = MaterialTheme.colorScheme.primary

    val billingManager = remember(context) {
        PlayBillingManager(
            context = context,
            onPlanPurchaseSuccess = { plan ->
                viewModel.activateTestPlan(plan)
            }
        )
    }
    val billingState by billingManager.state.collectAsState()

    DisposableEffect(billingManager) {
        billingManager.connect()
        onDispose { billingManager.endConnection() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioDarkBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("plans_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Planes",
            color = TextPrimaryDark,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Precios mensuales en pesos colombianos (COP). Cada video dura 6 segundos.",
            color = TextSecondaryDark,
            fontSize = 13.sp
        )

        // Test Mode Banner
        Surface(
            color = StudioSurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, BrightAmber.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Science,
                    contentDescription = null,
                    tint = BrightAmber,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Google Play Billing en modo de prueba",
                        color = BrightAmber,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "No se cobrará dinero real todavía. Puedes cambiar de plan para probar tus cupos.",
                        color = TextSecondaryDark,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Current Quota Usage Card
        Card(
            colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, StudioCardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Plan actual: ${state.subscription.plan.displayName}",
                        color = TextPrimaryDark,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = state.subscription.plan.priceLabel,
                        color = accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (state.subscription.plan.monthlyVideos > 0) {
                    val monthlyLimit = state.subscription.plan.monthlyVideos
                    val monthlyUsed = state.monthlyQuota.usedCount
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Usados este mes", color = TextSecondaryDark, fontSize = 12.sp)
                            Text("$monthlyUsed / $monthlyLimit videos", color = TextPrimaryDark, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (monthlyUsed.toFloat() / monthlyLimit.coerceAtLeast(1)).coerceIn(0f, 1f) },
                            color = accent,
                            trackColor = StudioSurfaceDark,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(6.dp))
                        )
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Usados hoy (máx. 2/día)", color = TextSecondaryDark, fontSize = 12.sp)
                            Text("${state.quota.usedCount} / ${state.quota.dailyLimit} videos", color = TextPrimaryDark, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (state.quota.usedCount.toFloat() / state.quota.dailyLimit.coerceAtLeast(1)).coerceIn(0f, 1f) },
                            color = MintGreen,
                            trackColor = StudioSurfaceDark,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(6.dp))
                        )
                    }

                    Text(
                        text = "Solo se descuenta un cupo si el video se crea correctamente.",
                        color = TextMutedDark,
                        fontSize = 11.sp
                    )
                } else {
                    Text(
                        text = "El plan Gratis incluye solo guiones e ideas. Activa un plan abajo para generar videos.",
                        color = TextSecondaryDark,
                        fontSize = 12.sp
                    )
                }
            }
        }

        if (!state.statusMessage.isNullOrBlank()) {
            Surface(
                color = MintGreen.copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MintGreen.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(state.statusMessage!!, color = MintGreen, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
        }

        if (!state.errorMessage.isNullOrBlank()) {
            Surface(
                color = accent.copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(state.errorMessage!!, color = TextPrimaryDark, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
        }

        if (billingState is BillingUiState.Error) {
            Text(
                text = (billingState as BillingUiState.Error).message,
                color = accent,
                fontSize = 12.sp
            )
        }

        // Plan Cards
        SubscriptionPlan.entries.forEach { plan ->
            val isCurrent = state.subscription.plan == plan
            val isPopular = plan == SubscriptionPlan.CREATOR
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(
                    width = if (isCurrent || isPopular) 1.5.dp else 1.dp,
                    color = when {
                        isCurrent -> MintGreen
                        isPopular -> accent
                        else -> StudioCardBorder
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plan_card_${plan.planId.lowercase()}")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = plan.displayName,
                                color = TextPrimaryDark,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = plan.tagline,
                                color = if (isPopular) accent else TextSecondaryDark,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Text(
                            text = plan.priceLabel,
                            color = TextPrimaryDark,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    plan.features.forEach { feature ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = if (isCurrent) MintGreen else accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = feature,
                                color = TextSecondaryDark,
                                fontSize = 13.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            // Try Google Play Billing first when products exist; otherwise use safe test-mode activation.
                            val launchedPlay = billingManager.launchPurchaseFlow(activity, plan)
                            if (!launchedPlay) {
                                viewModel.activateTestPlan(plan)
                            }
                        },
                        enabled = !isCurrent && !state.isUpdatingPlan,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isPopular) accent else StudioSurfaceDark,
                            disabledContainerColor = MintGreen.copy(alpha = 0.16f)
                        ),
                        border = if (!isCurrent && !isPopular) BorderStroke(1.dp, StudioCardBorder) else null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("select_plan_${plan.planId.lowercase()}")
                    ) {
                        Text(
                            text = when {
                                isCurrent -> "Plan activo"
                                state.isUpdatingPlan -> "Actualizando..."
                                plan == SubscriptionPlan.FREE -> "Cambiar a Gratis (prueba)"
                                else -> "Probar ${plan.displayName} (sin cobro)"
                            },
                            color = if (isCurrent) MintGreen else Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}
