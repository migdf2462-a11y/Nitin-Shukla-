package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.MayaRoutes
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaPill
import com.example.ui.theme.MayaPrimaryButton
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun GamesHubScreen(
    onOpenGame: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val games = listOf(
        Triple("Chess", "Classic 8×8 Chess with Maya's original pieces vs AI", MayaRoutes.GAME_CHESS),
        Triple("Carrom", "Strike & pocket black/white coins + Queen vs Maya", MayaRoutes.GAME_CARROM),
        Triple("Ludo", "Roll dice and race your tokens home vs Maya", MayaRoutes.GAME_LUDO),
        Triple("Snakes & Ladders", "Climb ladders & dodge snakes to square 100", MayaRoutes.GAME_SNAKES),
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        games.forEachIndexed { idx, (title, sub, route) ->
            val icon = when (idx) {
                0 -> Icons.Rounded.GridOn
                1 -> Icons.Rounded.TrackChanges
                2 -> Icons.Rounded.Casino
                else -> Icons.Rounded.SportsEsports
            }
            MayaCard(
                modifier = Modifier.fillMaxWidth().testTag("game_card_$route"),
                elevated = true,
                onClick = { onOpenGame(route) },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = title, tint = palette.primary, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                }
            }
        }
    }
}

// ==================== CHESS (Original Assets + AI Opponent) ====================
private enum class PieceColor { WHITE, BLACK }
private enum class PieceType(val score: Int) { PAWN(1), KNIGHT(3), BISHOP(3), ROOK(5), QUEEN(9), KING(100) }
private data class ChessPiece(val color: PieceColor, val type: PieceType)

private fun initialChessBoard(): Array<Array<ChessPiece?>> {
    val b = Array(8) { arrayOfNulls<ChessPiece>(8) }
    val back = listOf(
        PieceType.ROOK, PieceType.KNIGHT, PieceType.BISHOP, PieceType.QUEEN,
        PieceType.KING, PieceType.BISHOP, PieceType.KNIGHT, PieceType.ROOK,
    )
    for (c in 0..7) {
        b[0][c] = ChessPiece(PieceColor.BLACK, back[c])
        b[1][c] = ChessPiece(PieceColor.BLACK, PieceType.PAWN)
        b[6][c] = ChessPiece(PieceColor.WHITE, PieceType.PAWN)
        b[7][c] = ChessPiece(PieceColor.WHITE, back[c])
    }
    return b
}

private fun pieceDrawable(piece: ChessPiece): Int = when (piece.color) {
    PieceColor.WHITE -> when (piece.type) {
        PieceType.PAWN -> R.drawable.chess_w_pawn
        PieceType.KNIGHT -> R.drawable.chess_w_knight
        PieceType.BISHOP -> R.drawable.chess_w_bishop
        PieceType.ROOK -> R.drawable.chess_w_rook
        PieceType.QUEEN -> R.drawable.chess_w_queen
        PieceType.KING -> R.drawable.chess_w_king
    }
    PieceColor.BLACK -> when (piece.type) {
        PieceType.PAWN -> R.drawable.chess_b_pawn
        PieceType.KNIGHT -> R.drawable.chess_b_knight
        PieceType.BISHOP -> R.drawable.chess_b_bishop
        PieceType.ROOK -> R.drawable.chess_b_rook
        PieceType.QUEEN -> R.drawable.chess_b_queen
        PieceType.KING -> R.drawable.chess_b_king
    }
}

private fun legalMovesFor(board: Array<Array<ChessPiece?>>, r: Int, c: Int): List<Pair<Int, Int>> {
    val p = board[r][c] ?: return emptyList()
    val res = mutableListOf<Pair<Int, Int>>()
    fun inBounds(rr: Int, cc: Int) = rr in 0..7 && cc in 0..7

    when (p.type) {
        PieceType.PAWN -> {
            val dir = if (p.color == PieceColor.WHITE) -1 else 1
            val startRow = if (p.color == PieceColor.WHITE) 6 else 1
            if (inBounds(r + dir, c) && board[r + dir][c] == null) {
                res.add(r + dir to c)
                if (r == startRow && board[r + 2 * dir][c] == null) {
                    res.add(r + 2 * dir to c)
                }
            }
            for (dc in listOf(-1, 1)) {
                val nr = r + dir
                val nc = c + dc
                if (inBounds(nr, nc) && board[nr][nc]?.color != null && board[nr][nc]?.color != p.color) {
                    res.add(nr to nc)
                }
            }
        }
        PieceType.KNIGHT -> {
            val jumps = listOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)
            for ((dr, dc) in jumps) {
                val nr = r + dr; val nc = c + dc
                if (inBounds(nr, nc) && board[nr][nc]?.color != p.color) res.add(nr to nc)
            }
        }
        PieceType.KING -> {
            for (dr in -1..1) for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val nr = r + dr; val nc = c + dc
                if (inBounds(nr, nc) && board[nr][nc]?.color != p.color) res.add(nr to nc)
            }
        }
        PieceType.ROOK, PieceType.BISHOP, PieceType.QUEEN -> {
            val dirs = buildList {
                if (p.type != PieceType.BISHOP) addAll(listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1))
                if (p.type != PieceType.ROOK) addAll(listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1))
            }
            for ((dr, dc) in dirs) {
                var nr = r + dr; var nc = c + dc
                while (inBounds(nr, nc)) {
                    val target = board[nr][nc]
                    if (target == null) {
                        res.add(nr to nc)
                    } else {
                        if (target.color != p.color) res.add(nr to nc)
                        break
                    }
                    nr += dr; nc += dc
                }
            }
        }
    }
    return res
}

private fun applyChessMove(board: Array<Array<ChessPiece?>>, from: Pair<Int, Int>, to: Pair<Int, Int>): Array<Array<ChessPiece?>> {
    val next = Array(8) { r -> board[r].copyOf() }
    val moving = next[from.first][from.second] ?: return next
    val promoted = if (moving.type == PieceType.PAWN && (to.first == 0 || to.first == 7)) {
        moving.copy(type = PieceType.QUEEN)
    } else moving
    next[to.first][to.second] = promoted
    next[from.first][from.second] = null
    return next
}

@Composable
fun ChessScreen(modifier: Modifier = Modifier) {
    val palette = LocalMayaTheme.current.palette
    var board by remember { mutableStateOf(initialChessBoard()) }
    var turn by remember { mutableStateOf(PieceColor.WHITE) }
    var selected by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var statusText by remember { mutableStateOf("Your turn (White)") }
    var gameOver by remember { mutableStateOf(false) }

    val legalTargets = remember(board, selected) {
        selected?.let { legalMovesFor(board, it.first, it.second) } ?: emptyList()
    }

    LaunchedEffect(turn, gameOver) {
        if (turn == PieceColor.BLACK && !gameOver) {
            delay(450)
            val allBlackMoves = buildList {
                for (r in 0..7) for (c in 0..7) {
                    if (board[r][c]?.color == PieceColor.BLACK) {
                        legalMovesFor(board, r, c).forEach { to ->
                            val capScore = board[to.first][to.second]?.type?.score ?: 0
                            add(Triple(r to c, to, capScore))
                        }
                    }
                }
            }
            if (allBlackMoves.isEmpty()) {
                statusText = "Game over — You win!"
                gameOver = true
            } else {
                val bestScore = allBlackMoves.maxOf { it.third }
                val best = allBlackMoves.filter { it.third == bestScore }.random()
                val captured = board[best.second.first][best.second.second]
                board = applyChessMove(board, best.first, best.second)
                if (captured?.type == PieceType.KING) {
                    statusText = "Maya captured your King — Maya wins!"
                    gameOver = true
                } else {
                    turn = PieceColor.WHITE
                    statusText = "Your turn (White)"
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(statusText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = palette.primary)
                IconButton(
                    onClick = {
                        board = initialChessBoard()
                        turn = PieceColor.WHITE
                        selected = null
                        statusText = "Your turn (White)"
                        gameOver = false
                    },
                    modifier = Modifier.testTag("chess_reset_btn"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "New game", tint = palette.textPrimary)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .border(2.dp, palette.border, RoundedCornerShape(16.dp)),
        ) {
            Image(
                painter = painterResource(id = R.drawable.chess_board),
                contentDescription = "Chess board",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )

            Column(modifier = Modifier.fillMaxSize()) {
                for (r in 0..7) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        for (c in 0..7) {
                            val isSel = selected == (r to c)
                            val isTarget = (r to c) in legalTargets
                            val piece = board[r][c]
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .background(
                                        when {
                                            isSel -> palette.primary.copy(alpha = 0.45f)
                                            isTarget -> palette.success.copy(alpha = 0.35f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .clickable(enabled = !gameOver && turn == PieceColor.WHITE) {
                                        val curSel = selected
                                        if (curSel != null && (r to c) in legalTargets) {
                                            val captured = board[r][c]
                                            board = applyChessMove(board, curSel, r to c)
                                            selected = null
                                            if (captured?.type == PieceType.KING) {
                                                statusText = "Checkmate! You win!"
                                                gameOver = true
                                            } else {
                                                turn = PieceColor.BLACK
                                                statusText = "Maya is thinking…"
                                            }
                                        } else if (piece?.color == PieceColor.WHITE) {
                                            selected = r to c
                                        } else {
                                            selected = null
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (piece != null) {
                                    Image(
                                        painter = painterResource(id = pieceDrawable(piece)),
                                        contentDescription = "${piece.color} ${piece.type}",
                                        modifier = Modifier.fillMaxSize(0.84f),
                                        contentScale = ContentScale.Fit,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================== CARROM ====================
private data class CarromCoin(val x: Float, val y: Float, val color: Color, val isQueen: Boolean = false)

@Composable
fun CarromScreen(modifier: Modifier = Modifier) {
    val palette = LocalMayaTheme.current.palette
    val coins = remember {
        mutableStateListOf(
            CarromCoin(0.5f, 0.5f, Color(0xFFE11D48), isQueen = true),
            CarromCoin(0.42f, 0.46f, Color(0xFFF8FAFC)),
            CarromCoin(0.58f, 0.46f, Color(0xFF1E293B)),
            CarromCoin(0.5f, 0.39f, Color(0xFFF8FAFC)),
            CarromCoin(0.43f, 0.56f, Color(0xFF1E293B)),
            CarromCoin(0.57f, 0.56f, Color(0xFFF8FAFC)),
            CarromCoin(0.5f, 0.61f, Color(0xFF1E293B)),
        )
    }
    var strikerX by remember { mutableFloatStateOf(0.5f) }
    var aimDeg by remember { mutableFloatStateOf(-90f) }
    var power by remember { mutableFloatStateOf(0.7f) }
    var myScore by remember { mutableIntStateOf(0) }
    var mayaScore by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Aim & shoot from the baseline!") }

    fun resetCarrom() {
        coins.clear()
        coins.addAll(
            listOf(
                CarromCoin(0.5f, 0.5f, Color(0xFFE11D48), isQueen = true),
                CarromCoin(0.42f, 0.46f, Color(0xFFF8FAFC)),
                CarromCoin(0.58f, 0.46f, Color(0xFF1E293B)),
                CarromCoin(0.5f, 0.39f, Color(0xFFF8FAFC)),
                CarromCoin(0.43f, 0.56f, Color(0xFF1E293B)),
                CarromCoin(0.57f, 0.56f, Color(0xFFF8FAFC)),
                CarromCoin(0.5f, 0.61f, Color(0xFF1E293B)),
            )
        )
        myScore = 0; mayaScore = 0; status = "Aim & shoot from the baseline!"
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("You: $myScore  ·  Maya: $mayaScore", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                IconButton(onClick = ::resetCarrom) { Icon(Icons.Rounded.Refresh, contentDescription = "Reset Carrom") }
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = palette.primary)
        }

        MayaCard(modifier = Modifier.fillMaxWidth().aspectRatio(1f), contentPadding = 8.dp) {
            Canvas(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Color(0xFFF3DEC0))) {
                val w = size.width; val h = size.height
                val pocketR = w * 0.06f
                listOf(Offset(pocketR, pocketR), Offset(w - pocketR, pocketR), Offset(pocketR, h - pocketR), Offset(w - pocketR, h - pocketR)).forEach {
                    drawCircle(Color(0xFF271810), radius = pocketR, center = it)
                }
                drawRect(Color(0xFF8C5A34), topLeft = Offset(w * 0.14f, h * 0.84f), size = Size(w * 0.72f, h * 0.04f), style = Stroke(3f))
                drawCircle(Color(0xFF9F1239), radius = w * 0.12f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(3f))

                coins.forEach { coin ->
                    drawCircle(coin.color, radius = w * 0.036f, center = Offset(coin.x * w, coin.y * h))
                    drawCircle(Color.Black.copy(alpha = 0.25f), radius = w * 0.036f, center = Offset(coin.x * w, coin.y * h), style = Stroke(2f))
                }

                // Striker + aim line
                val sx = strikerX * w; val sy = h * 0.86f
                val rad = aimDeg * PI / 180.0
                val aimEnd = Offset(sx + (cos(rad) * w * 0.35f * power).toFloat(), sy + (sin(rad) * h * 0.35f * power).toFloat())
                drawLine(palette.primary, Offset(sx, sy), aimEnd, strokeWidth = 5f)
                drawCircle(palette.primary, radius = w * 0.044f, center = Offset(sx, sy))
            }
        }

        Text("Striker Position", style = MaterialTheme.typography.labelMedium)
        Slider(value = strikerX, onValueChange = { strikerX = it }, valueRange = 0.20f..0.80f)
        Text("Aim Angle", style = MaterialTheme.typography.labelMedium)
        Slider(value = aimDeg, onValueChange = { aimDeg = it }, valueRange = -150f..-30f)

        MayaPrimaryButton(
            text = "Strike!",
            onClick = {
                val rad = aimDeg * PI / 180.0
                val dx = cos(rad).toFloat(); val dy = sin(rad).toFloat()
                var hitIdx = -1
                var bestDist = Float.MAX_VALUE
                coins.forEachIndexed { i, coin ->
                    val vx = coin.x - strikerX; val vy = coin.y - 0.86f
                    val proj = vx * dx + vy * dy
                    if (proj > 0f) {
                        val perp = abs(vx * (-dy) + vy * dx)
                        if (perp < 0.09f && proj < bestDist) {
                            bestDist = proj; hitIdx = i
                        }
                    }
                }
                if (hitIdx >= 0) {
                    val target = coins[hitIdx]
                    val nx = (target.x + dx * 0.35f * power).coerceIn(0.06f, 0.94f)
                    val ny = (target.y + dy * 0.35f * power).coerceIn(0.06f, 0.94f)
                    val pocketed = (nx < 0.12f || nx > 0.88f) && (ny < 0.12f || ny > 0.88f)
                    if (pocketed || Random.nextFloat() < 0.35f * power) {
                        val pts = if (target.isQueen) 3 else 1
                        myScore += pts
                        coins.removeAt(hitIdx)
                        status = if (target.isQueen) "Pocketed the Queen (+3)!" else "Nice shot! Pocketed (+1)."
                    } else {
                        coins[hitIdx] = target.copy(x = nx, y = ny)
                        status = "Clean hit! Repositioned coin."
                    }
                } else {
                    status = "Missed — adjust aim angle!"
                }
                if (coins.isNotEmpty() && Random.nextFloat() < 0.42f) {
                    val cIdx = coins.indices.random()
                    val taken = coins.removeAt(cIdx)
                    mayaScore += if (taken.isQueen) 3 else 1
                    status += " Maya also pocketed a coin!"
                }
                if (coins.isEmpty()) {
                    status = if (myScore >= mayaScore) "Board cleared — You win ($myScore-$mayaScore)!" else "Board cleared — Maya wins ($mayaScore-$myScore)!"
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("carrom_strike_btn"),
        )
    }
}

// ==================== LUDO ====================
@Composable
fun LudoScreen(modifier: Modifier = Modifier) {
    val palette = LocalMayaTheme.current.palette
    var playerPos by remember { mutableIntStateOf(0) } // 0..30
    var mayaPos by remember { mutableIntStateOf(0) }
    var lastRoll by remember { mutableIntStateOf(1) }
    var status by remember { mutableStateOf("Tap Roll Dice to start Ludo!") }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("You: $playerPos/30  ·  Maya: $mayaPos/30", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                IconButton(onClick = { playerPos = 0; mayaPos = 0; lastRoll = 1; status = "Reset! Roll Dice." }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reset Ludo")
                }
            }
            Text("Last Dice: $lastRoll · $status", style = MaterialTheme.typography.bodySmall, color = palette.primary)
        }

        MayaCard(modifier = Modifier.fillMaxWidth().aspectRatio(1f), contentPadding = 8.dp) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cell = size.minDimension / 6f
                for (r in 0..5) for (c in 0..5) {
                    val col = when {
                        r < 2 && c < 2 -> Color(0xFFEF4444).copy(alpha = 0.25f)
                        r >= 4 && c >= 4 -> Color(0xFF3B82F6).copy(alpha = 0.25f)
                        r in 2..3 && c in 2..3 -> Color(0xFFFACC15).copy(alpha = 0.35f)
                        else -> palette.elevated
                    }
                    drawRect(col, Offset(c * cell + 2f, r * cell + 2f), Size(cell - 4f, cell - 4f))
                }
                val pAngle = (playerPos / 30f) * 2 * PI
                val mAngle = (mayaPos / 30f) * 2 * PI
                val cx = size.width / 2f; val cy = size.height / 2f
                val radP = size.minDimension * (0.40f - (playerPos / 30f) * 0.32f)
                val radM = size.minDimension * (0.40f - (mayaPos / 30f) * 0.32f)
                drawCircle(Color(0xFF3B82F6), radius = 18.dp.toPx(), center = Offset(cx + (cos(pAngle) * radP).toFloat(), cy + (sin(pAngle) * radP).toFloat()))
                drawCircle(Color(0xFFEF4444), radius = 16.dp.toPx(), center = Offset(cx + (cos(mAngle) * radM).toFloat(), cy + (sin(mAngle) * radM).toFloat()))
            }
        }

        MayaPrimaryButton(
            text = "Roll Dice",
            onClick = {
                if (playerPos >= 30 || mayaPos >= 30) {
                    playerPos = 0; mayaPos = 0
                }
                val r1 = Random.nextInt(1, 7)
                lastRoll = r1
                playerPos = (playerPos + r1).coerceAtMost(30)
                if (playerPos == 30) {
                    status = "You rolled $r1 and reached Home first — You Win!"
                } else {
                    val r2 = Random.nextInt(1, 7)
                    mayaPos = (mayaPos + r2).coerceAtMost(30)
                    status = if (mayaPos == 30) "You rolled $r1 · Maya rolled $r2 and reached Home!" else "You rolled $r1 · Maya rolled $r2"
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("ludo_roll_btn"),
        )
    }
}

// ==================== SNAKES & LADDERS ====================
@Composable
fun SnakesLaddersScreen(modifier: Modifier = Modifier) {
    val palette = LocalMayaTheme.current.palette
    val jumps = remember {
        mapOf(
            4 to 25, 13 to 46, 33 to 49, 42 to 63, 50 to 69, 62 to 81, 74 to 92, // Ladders
            27 to 5, 40 to 3, 43 to 18, 54 to 31, 66 to 45, 89 to 53, 97 to 78,   // Snakes
        )
    }
    var p1 by remember { mutableIntStateOf(1) }
    var maya by remember { mutableIntStateOf(1) }
    var status by remember { mutableStateOf("Square 1 — Roll Dice to climb to 100!") }

    fun coordFor(square: Int, cell: Float): Offset {
        val idx = (square - 1).coerceIn(0, 99)
        val rowFromBottom = idx / 10
        val colInRow = idx % 10
        val col = if (rowFromBottom % 2 == 0) colInRow else 9 - colInRow
        val row = 9 - rowFromBottom
        return Offset((col + 0.5f) * cell, (row + 0.5f) * cell)
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("You: $p1  ·  Maya: $maya", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                IconButton(onClick = { p1 = 1; maya = 1; status = "Reset to square 1!" }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reset board")
                }
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = palette.primary)
        }

        MayaCard(modifier = Modifier.fillMaxWidth().aspectRatio(1f), contentPadding = 8.dp) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cell = size.minDimension / 10f
                for (r in 0..9) for (c in 0..9) {
                    val even = (r + c) % 2 == 0
                    drawRect(
                        color = if (even) palette.elevated else palette.surface,
                        topLeft = Offset(c * cell, r * cell),
                        size = Size(cell, cell),
                    )
                }
                jumps.forEach { (start, end) ->
                    val isLadder = end > start
                    drawLine(
                        color = if (isLadder) palette.success else palette.error,
                        start = coordFor(start, cell),
                        end = coordFor(end, cell),
                        strokeWidth = 5f,
                    )
                }
                drawCircle(palette.primary, radius = cell * 0.34f, center = coordFor(p1, cell))
                drawCircle(palette.warning, radius = cell * 0.28f, center = coordFor(maya, cell))
            }
        }

        MayaPrimaryButton(
            text = "Roll Dice",
            onClick = {
                if (p1 >= 100 || maya >= 100) {
                    p1 = 1; maya = 1
                }
                val r1 = Random.nextInt(1, 7)
                var next1 = if (p1 + r1 <= 100) p1 + r1 else p1
                var event1 = ""
                jumps[next1]?.let { dest ->
                    event1 = if (dest > next1) " (Ladder -> $dest!)" else " (Snake -> $dest!)"
                    next1 = dest
                }
                p1 = next1
                if (p1 == 100) {
                    status = "Rolled $r1 and reached 100 — You Win!"
                } else {
                    val r2 = Random.nextInt(1, 7)
                    var next2 = if (maya + r2 <= 100) maya + r2 else maya
                    jumps[next2]?.let { next2 = it }
                    maya = next2
                    status = "You rolled $r1 -> $p1$event1 · Maya rolled $r2 -> $maya"
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("snakes_roll_btn"),
        )
    }
}
