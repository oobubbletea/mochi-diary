package com.localdiary.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun FoodSlip(enabled: Boolean, addPhoto: (() -> Unit)?,
                      photos: @Composable () -> Unit, fields: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().trackSlip().clip(RoundedCornerShape(topStart=24.dp,topEnd=24.dp,bottomStart=6.dp,bottomEnd=6.dp))
        .background(CardPaper)) {
        Column(Modifier.padding(start=18.dp,end=18.dp,top=12.dp,bottom=6.dp).testTag("order-fields"), content=fields)
        ReceiptFold()
        Row(Modifier.fillMaxWidth().padding(start=6.dp,end=19.dp,top=4.dp,bottom=6.dp),
            verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.SpaceBetween) {
            if(addPhoto==null) Spacer(Modifier.width(1.dp)) else TextButton(addPhoto,enabled=enabled,contentPadding=PaddingValues(horizontal=12.dp)) {
                JournalIcon(JournalIcons.Photo,null,Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.add_photo),style=MaterialTheme.typography.labelLarge)
            }
            // Decorative ink marks only. No record information is encoded.
            Canvas(Modifier.width(68.dp).height(20.dp)) {
                val widths=intArrayOf(2,1,1,2,3,1,2,1,1,1,1,3,2,1,3,2,1,1,2,2,1,2,3,1,1,1,2,3,1,2,2,1,1,1,2)
                val unit=size.width / widths.sum()
                var left=0f
                widths.forEachIndexed { i,n ->
                    if(i%2==0) drawRect(Color(0xFFADB2B6),Offset(left,0f),Size(n*unit,size.height))
                    left+=n*unit
                }
            }
        }
        Box(Modifier.padding(horizontal=18.dp)) { photos() }
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val count=(size.width/12.dp.toPx()).roundToInt().coerceAtLeast(1)
            val pitch=size.width/count
            repeat(count) { drawCircle(Paper, pitch*.32f, Offset(pitch*(it+.5f),size.height)) }
        }
    }
}

@Composable
internal fun OrderField(icon:ImageVector, prominent:Boolean=false, content:@Composable ()->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top) {
        JournalIcon(icon,null,Modifier.padding(top=if(prominent)15.dp else 12.dp).size(19.dp),tint=SecondaryInk)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
internal fun DrinkChoices(current:DrinkType?, enabled:Boolean, change:(DrinkType)->Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        DrinkType.entries.forEach { type ->
            val selected=type==current
            val tint=when(type) {
                DrinkType.Coffee -> Color(0xFFE8F0F0)
                DrinkType.MilkTea -> Color(0xFFF7EDE2)
                DrinkType.Other -> Color(0xFFEDF2E6)
            }
            FlowRow(Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                .background(if(selected)tint else Color.Transparent)
                .selectable(selected,enabled,role=Role.RadioButton){change(type)}
                .heightIn(min=48.dp).padding(horizontal=4.dp,vertical=4.dp),
                itemVerticalAlignment=Alignment.CenterVertically,verticalArrangement=Arrangement.Center,
                horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterHorizontally)) {
                DrinkDrawing(type)
                Text(type.label,style=MaterialTheme.typography.labelLarge,color=if(selected)Ink else SecondaryInk)
            }
        }
    }
}

@Composable
private fun DrinkDrawing(type:DrinkType) {
    Canvas(Modifier.size(27.dp)) {
        scale(size.width/32f,pivot=Offset.Zero) {
            when(type) {
                DrinkType.Coffee -> {
                    drawOval(Color(0xFF8DAEB2),Offset(19f,11f),Size(10f,10f),style=Stroke(3f))
                    drawPath(Path().apply {
                        moveTo(3f,10f);lineTo(24f,10f);cubicTo(25f,31f,4f,31f,3f,10f);close()
                    }, Color(0xFFA9C6C7))
                    drawOval(Color(0xFFD8E5E4),Offset(3f,6f),Size(21f,8f))
                    drawOval(Color(0xFF825C47),Offset(5f,7.5f),Size(17f,5f))
                    drawArc(Color(0xFFF7E3BF),196f,138f,false,Offset(9f,9f),Size(8f,3f),style=Stroke(1.3f,cap=StrokeCap.Round))
                }
                DrinkType.MilkTea -> {
                    drawLine(Color(0xFF956C64),Offset(20f,2f),Offset(16f,12f),3f,StrokeCap.Round)
                    drawPath(Path().apply {
                        moveTo(6f,9f);lineTo(26f,9f);lineTo(23.5f,26f)
                        quadraticTo(23f,30f,11f,28f);quadraticTo(9f,28f,8.5f,26f);close()
                    },Color(0xFFCE9D72))
                    drawOval(Color(0xFFF1D4AC),Offset(5f,6f),Size(22f,6f))
                    repeat(3){drawCircle(Color(0xFF674B40),1.65f,Offset(12f+it*4f,24f-2f*(it%2)))}
                }
                DrinkType.Other -> {
                    drawCircle(Color(0xFFE2AF55),6f,Offset(22f,9f))
                    drawCircle(Color(0xFFFFE4A2),4.3f,Offset(22f,9f))
                    drawRoundRect(Color(0xFFC9DBD2),Offset(6f,9f),Size(17f,19f),CornerRadius(4f))
                    drawRoundRect(Color(0xFF9ABA99),Offset(6f,14f),Size(17f,14f),CornerRadius(4f))
                    drawLine(Color(0xFF799C87),Offset(10f,3f),Offset(14f,14f),2.3f,StrokeCap.Round)
                    drawCircle(Color(0xFFE4EAD2),2f,Offset(17f,17f))
                    drawCircle(Color(0xFFE4EAD2),1.4f,Offset(12f,21f))
                }
            }
        }
    }
}
