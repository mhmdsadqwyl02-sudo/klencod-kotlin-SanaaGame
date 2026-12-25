package com.sanaa.training

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.*
import kotlin.random.Random

class MainActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        game = Game(this)
        setContentView(game)
    }
    private lateinit var game: Game
    override fun onPause() {
        super.onPause()
        game.lan.stop()
    }
}

class Gun(val name: String, val damage: Int, val delay: Float, val size: Int, val spread: Float, val pellets: Int) {
    var ammo = size
    var reserve = size * 3
}
class Bullet(var x: Float, var y: Float, val dx: Float, val dy: Float, val damage: Int, var life: Float, val mine: Boolean = true)
class Enemy(var x: Float, var y: Float, var aim: Float, var hp: Int, var seen: Long)
class Target(var x: Float, var y: Float, var hp: Int, var speed: Float)
class Loot(val x: Float, val y: Float, val medkit: Boolean)

// الساحة بوحدات ثابتة 1600×900 ثم تُكبّر لتناسب الشاشة
class Game(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val guns = listOf(
        Gun("Rifle", 30, .1f, 30, .03f, 1), Gun("SMG", 22, .07f, 30, .07f, 1),
        Gun("Sniper", 100, 1.5f, 5, 0f, 1), Gun("DMR", 50, .25f, 10, .01f, 1),
        Gun("Shotgun", 14, .9f, 6, .2f, 8), Gun("Pistol", 25, .15f, 15, .05f, 1))
    val lan = Lan(context)
    private val enemies = HashMap<String, Enemy>()
    private var sendTimer = 0f
    private var current = 0
    private var px = 800f
    private var py = 450f
    private var aim = -1.57f
    private var score = 0
    private var hp = 100
    private var cooldown = 0f
    private var reload = 0f
    private var last = SystemClock.uptimeMillis()
    private var moveId = -1
    private var fireId = -1
    private var mx = 0f
    private var my = 0f
    private val bullets = mutableListOf<Bullet>()
    private val targets = MutableList(8) { spawn() }
    private val loot = mutableListOf<Loot>()
    private var lootTimer = 4f

    private fun spawn() = Target(Random.nextFloat() * 1400 + 100, Random.nextFloat() * 300 + 100, 100,
        (Random.nextFloat() * 120 + 40) * if (Random.nextBoolean()) 1 else -1)

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = min((now - last) / 1000f, .05f)
        last = now
        update(dt)
        c.scale(width / 1600f, height / 900f)
        c.drawColor(Color.parseColor("#1F3320"))
        fun circle(x: Float, y: Float, r: Float, color: Int) { paint.color = color; c.drawCircle(x, y, r, paint) }
        fun text(s: String, x: Float, y: Float, size: Float = 34f) {
            paint.color = Color.WHITE; paint.textSize = size; paint.textAlign = Paint.Align.CENTER
            c.drawText(s, x, y, paint)
        }
        loot.forEach {
            circle(it.x, it.y, 22f, if (it.medkit) Color.RED else Color.YELLOW)
            text(if (it.medkit) "+" else "≡", it.x, it.y + 11)
        }
        targets.forEach {
            circle(it.x, it.y, 34f, Color.WHITE); circle(it.x, it.y, 23f, Color.RED); circle(it.x, it.y, 11f, Color.WHITE)
            paint.color = Color.GREEN
            c.drawRect(it.x - 34, it.y - 50, it.x - 34 + it.hp * .68f, it.y - 42, paint)
        }
        enemies.values.forEach {
            paint.color = Color.DKGRAY; paint.strokeWidth = 14f
            c.drawLine(it.x, it.y, it.x + cos(it.aim) * 52, it.y + sin(it.aim) * 52, paint)
            circle(it.x, it.y, 30f, Color.parseColor("#FF8A3D"))
            paint.color = Color.GREEN
            c.drawRect(it.x - 34, it.y - 50, it.x - 34 + it.hp * .68f, it.y - 42, paint)
        }
        circle(130f, 55f, 42f, if (lan.on) Color.parseColor("#2EA44F") else 0x66FFFFFF)
        text("LAN", 130f, 67f)
        if (lan.on) text("اللاعبون: ${enemies.size + 1}", 330f, 67f)
        bullets.forEach { circle(it.x, it.y, 5f, Color.YELLOW) }
        paint.color = Color.DKGRAY; paint.strokeWidth = 14f
        c.drawLine(px, py, px + cos(aim) * 52, py + sin(aim) * 52, paint)
        circle(px, py, 30f, Color.parseColor("#3D8BFF"))

        circle(200f, 680f, 130f, 0x44FFFFFF)
        circle(200f + mx * 90, 680f + my * 90, 55f, 0x99FFFFFF.toInt())
        circle(1400f, 660f, 105f, 0x99D73A49.toInt()); text("إطلاق", 1400f, 672f, 42f)
        circle(1190f, 780f, 70f, 0x66FFFFFF); text("تعبئة", 1190f, 792f)
        circle(1500f, 450f, 70f, 0x66FFFFFF); text("سلاح", 1500f, 462f)
        val g = guns[current]
        text("${g.name}   ${g.ammo} / ${g.reserve}" + if (reload > 0) "   …" else "", 800f, 860f, 42f)
        text("النقاط: $score      الصحة: $hp", 800f, 55f, 42f)
        postInvalidateOnAnimation()
    }

    private fun update(dt: Float) {
        val g = guns[current]
        px = (px + mx * 330 * dt).coerceIn(30f, 1570f)
        py = (py + my * 330 * dt).coerceIn(30f, 870f)
        // تصويب تلقائي نحو أقرب هدف
        receive()
        val points = enemies.values.map { it.x to it.y }.ifEmpty { targets.map { it.x to it.y } }
        points.minByOrNull { hypot(it.first - px, it.second - py) }?.let { aim = atan2(it.second - py, it.first - px) }
        sendTimer -= dt
        if (sendTimer <= 0) { sendTimer = .06f; lan.send("S", px, py, aim, hp) }
        cooldown -= dt
        if (reload > 0) {
            reload -= dt
            if (reload <= 0) {
                val n = min(g.size - g.ammo, g.reserve)
                g.ammo += n
                g.reserve -= n
            }
        } else if (fireId >= 0 && cooldown <= 0) {
            if (g.ammo == 0) startReload() else {
                g.ammo--
                cooldown = g.delay
                repeat(g.pellets) {
                    val a = aim + (Random.nextFloat() - .5f) * g.spread * 2
                    bullets.add(Bullet(px, py, cos(a) * 1500, sin(a) * 1500, g.damage, 1.2f))
                    lan.send("B", px, py, cos(a) * 1500, sin(a) * 1500, g.damage)
                }
            }
        }
        targets.forEach {
            it.x += it.speed * dt
            if (it.x < 40 || it.x > 1560) { it.speed = -it.speed; it.x = it.x.coerceIn(40f, 1560f) }
        }
        val iterator = bullets.iterator()
        while (iterator.hasNext()) {
            val b = iterator.next()
            b.x += b.dx * dt; b.y += b.dy * dt; b.life -= dt
            if (!b.mine) {
                if (hypot(px - b.x, py - b.y) < 34) {
                    hp -= b.damage
                    iterator.remove()
                    if (hp <= 0) {
                        lan.send("K", owners[b] ?: "")
                        hp = 100
                        px = Random.nextFloat() * 1400 + 100
                        py = Random.nextFloat() * 300 + 500
                    }
                } else if (b.life <= 0) iterator.remove()
                continue
            }
            if (enemies.values.any { hypot(it.x - b.x, it.y - b.y) < 34 }) { iterator.remove(); continue }
            val hit = targets.indexOfFirst { hypot(it.x - b.x, it.y - b.y) < 36 }
            if (hit >= 0) {
                targets[hit].hp -= b.damage
                if (targets[hit].hp <= 0) { targets[hit] = spawn(); score++ }
                iterator.remove()
            } else if (b.life <= 0) iterator.remove()
        }
        if (targets.any { hypot(it.x - px, it.y - py) < 64 }) hp = max(0, hp - 1)
        if (hp == 0) { hp = 100; score = 0; px = 800f; py = 750f }
        lootTimer -= dt
        if (lootTimer <= 0 && loot.size < 4) {
            lootTimer = 6f
            loot.add(Loot(Random.nextFloat() * 1200 + 200, Random.nextFloat() * 500 + 150, Random.nextInt(3) == 0))
        }
        loot.removeAll {
            val taken = hypot(it.x - px, it.y - py) < 52
            if (taken) { if (it.medkit) hp = min(100, hp + 40) else g.reserve += g.size * 2 }
            taken
        }
    }

    private val owners = java.util.WeakHashMap<Bullet, String>()

    private fun receive() {
        val now = SystemClock.uptimeMillis()
        while (true) {
            val m = lan.inbox.poll() ?: break
            try {
                when (m[1]) {
                    "S" -> if (enemies.size < 16 || m[2] in enemies)
                        enemies[m[2]] = Enemy(m[3].toFloat(), m[4].toFloat(), m[5].toFloat(), m[6].toInt().coerceIn(0, 100), now)
                    "B" -> {
                        val b = Bullet(m[3].toFloat(), m[4].toFloat(), m[5].toFloat(), m[6].toFloat(), m[7].toInt().coerceIn(0, 100), 1.2f, false)
                        bullets.add(b)
                        owners[b] = m[2]
                    }
                    "K" -> if (m.getOrNull(3) == lan.id) score++
                }
            } catch (e: Exception) { }
        }
        enemies.values.removeAll { now - it.seen > 3000 || !lan.on }
    }

    private fun startReload() {
        val g = guns[current]
        if (reload <= 0 && g.ammo < g.size && g.reserve > 0) reload = 1.3f
    }

    private fun stick(x: Float, y: Float) {
        val dx = (x - 200) / 130
        val dy = (y - 680) / 130
        val len = max(1f, hypot(dx, dy))
        mx = dx / len
        my = dy / len
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val sx = 1600f / width
        val sy = 900f / height
        val i = e.actionIndex
        val id = e.getPointerId(i)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = e.getX(i) * sx
                val y = e.getY(i) * sy
                if (hypot(x - 130, y - 55) < 70) { if (lan.on) lan.stop() else lan.start() }
                else if (x < 600 && y > 400) { moveId = id; stick(x, y) }
                else if (hypot(x - 1400, y - 660) < 120) fireId = id
                else if (hypot(x - 1190, y - 780) < 85) startReload()
                else if (hypot(x - 1500, y - 450) < 85) { current = (current + 1) % guns.size; reload = 0f }
            }
            MotionEvent.ACTION_MOVE -> {
                val n = e.findPointerIndex(moveId)
                if (n >= 0) stick(e.getX(n) * sx, e.getY(n) * sy)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (id == moveId) { moveId = -1; mx = 0f; my = 0f }
                if (id == fireId) fireId = -1
            }
        }
        return true
    }
}