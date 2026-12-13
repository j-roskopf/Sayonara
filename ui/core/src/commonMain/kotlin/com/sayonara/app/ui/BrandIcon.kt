package com.sayonara.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val SayonaraMoonIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "SayonaraMoon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 512f,
        viewportHeight = 512f,
    ).apply {
        path(
            fill = SolidColor(Color.White),
            pathFillType = PathFillType.EvenOdd,
        ) {
            moveTo(196.00f, 0.47f)
            curveTo(197.83f, 0.65f, 200.83f, 0.97f, 203.00f, 1.94f)
            curveTo(205.17f, 2.91f, 207.43f, 4.62f, 209.00f, 6.30f)
            curveTo(210.57f, 7.98f, 211.70f, 9.88f, 212.40f, 12.00f)
            curveTo(213.10f, 14.12f, 213.37f, 16.83f, 213.20f, 19.00f)
            curveTo(213.03f, 21.17f, 213.78f, 21.17f, 211.38f, 25.00f)
            curveTo(208.98f, 28.83f, 202.24f, 37.00f, 198.82f, 42.00f)
            curveTo(195.41f, 47.00f, 193.37f, 50.50f, 190.89f, 55.00f)
            curveTo(188.42f, 59.50f, 186.17f, 64.00f, 183.98f, 69.00f)
            curveTo(181.79f, 74.00f, 179.47f, 80.00f, 177.75f, 85.00f)
            curveTo(176.03f, 90.00f, 175.18f, 91.83f, 173.66f, 99.00f)
            curveTo(172.15f, 106.17f, 169.67f, 119.83f, 168.66f, 128.00f)
            curveTo(167.65f, 136.17f, 167.61f, 141.50f, 167.60f, 148.00f)
            curveTo(167.59f, 154.50f, 167.91f, 160.50f, 168.59f, 167.00f)
            curveTo(169.27f, 173.50f, 170.47f, 181.00f, 171.68f, 187.00f)
            curveTo(172.88f, 193.00f, 173.99f, 197.17f, 175.81f, 203.00f)
            curveTo(177.63f, 208.83f, 180.43f, 216.67f, 182.58f, 222.00f)
            curveTo(184.74f, 227.33f, 185.56f, 229.17f, 188.77f, 235.00f)
            curveTo(191.98f, 240.83f, 198.03f, 251.17f, 201.83f, 257.00f)
            curveTo(205.64f, 262.83f, 207.82f, 265.50f, 211.59f, 270.00f)
            curveTo(215.36f, 274.50f, 220.04f, 279.61f, 224.44f, 284.00f)
            curveTo(228.84f, 288.39f, 233.24f, 292.44f, 238.00f, 296.34f)
            curveTo(242.76f, 300.24f, 248.00f, 304.05f, 253.00f, 307.41f)
            curveTo(258.00f, 310.76f, 262.83f, 313.66f, 268.00f, 316.46f)
            curveTo(273.17f, 319.27f, 278.17f, 321.78f, 284.00f, 324.25f)
            curveTo(289.83f, 326.72f, 297.17f, 329.43f, 303.00f, 331.28f)
            curveTo(308.83f, 333.14f, 311.83f, 334.04f, 319.00f, 335.39f)
            curveTo(326.17f, 336.74f, 336.67f, 338.71f, 346.00f, 339.36f)
            curveTo(355.33f, 340.01f, 367.33f, 339.63f, 375.00f, 339.28f)
            curveTo(382.67f, 338.93f, 386.17f, 338.24f, 392.00f, 337.26f)
            curveTo(397.83f, 336.28f, 404.33f, 334.92f, 410.00f, 333.40f)
            curveTo(415.67f, 331.89f, 420.67f, 330.16f, 426.00f, 328.16f)
            curveTo(431.33f, 326.17f, 436.83f, 323.89f, 442.00f, 321.44f)
            curveTo(447.17f, 318.99f, 452.17f, 316.31f, 457.00f, 313.47f)
            curveTo(461.83f, 310.63f, 466.33f, 307.73f, 471.00f, 304.42f)
            curveTo(475.67f, 301.10f, 481.50f, 295.90f, 485.00f, 293.59f)
            curveTo(488.50f, 291.29f, 489.67f, 291.08f, 492.00f, 290.58f)
            curveTo(494.33f, 290.09f, 497.00f, 290.29f, 499.00f, 290.62f)
            curveTo(501.00f, 290.96f, 502.49f, 291.67f, 504.00f, 292.57f)
            curveTo(505.51f, 293.46f, 506.88f, 294.26f, 508.08f, 296.00f)
            curveTo(509.29f, 297.74f, 510.71f, 300.83f, 511.24f, 303.00f)
            curveTo(511.76f, 305.17f, 512.39f, 303.83f, 511.21f, 309.00f)
            curveTo(510.03f, 314.17f, 506.48f, 326.83f, 504.17f, 334.00f)
            curveTo(501.86f, 341.17f, 500.15f, 345.50f, 497.36f, 352.00f)
            curveTo(494.58f, 358.50f, 490.95f, 366.33f, 487.45f, 373.00f)
            curveTo(483.94f, 379.67f, 479.72f, 386.67f, 476.35f, 392.00f)
            curveTo(472.98f, 397.33f, 471.60f, 399.33f, 467.24f, 405.00f)
            curveTo(462.88f, 410.67f, 455.57f, 419.94f, 450.19f, 426.00f)
            curveTo(444.82f, 432.06f, 440.03f, 436.66f, 435.00f, 441.34f)
            curveTo(429.97f, 446.03f, 425.50f, 449.81f, 420.00f, 454.12f)
            curveTo(414.50f, 458.43f, 406.67f, 464.02f, 402.00f, 467.22f)
            curveTo(397.33f, 470.41f, 395.33f, 471.31f, 392.00f, 473.30f)
            curveTo(388.67f, 475.29f, 387.17f, 476.49f, 382.00f, 479.16f)
            curveTo(376.83f, 481.82f, 367.00f, 486.61f, 361.00f, 489.31f)
            curveTo(355.00f, 492.01f, 352.17f, 493.20f, 346.00f, 495.35f)
            curveTo(339.83f, 497.51f, 330.83f, 500.41f, 324.00f, 502.25f)
            curveTo(317.17f, 504.08f, 312.17f, 505.16f, 305.00f, 506.38f)
            curveTo(297.83f, 507.59f, 290.83f, 508.90f, 281.00f, 509.56f)
            curveTo(271.17f, 510.23f, 255.50f, 510.58f, 246.00f, 510.38f)
            curveTo(236.50f, 510.17f, 232.83f, 509.66f, 224.00f, 508.32f)
            curveTo(215.17f, 506.97f, 201.83f, 504.45f, 193.00f, 502.30f)
            curveTo(184.17f, 500.16f, 178.67f, 498.24f, 171.00f, 495.43f)
            curveTo(163.33f, 492.62f, 154.50f, 488.99f, 147.00f, 485.45f)
            curveTo(139.50f, 481.91f, 133.00f, 478.37f, 126.00f, 474.17f)
            curveTo(119.00f, 469.97f, 111.97f, 465.43f, 105.00f, 460.23f)
            curveTo(98.03f, 455.04f, 90.50f, 448.74f, 84.17f, 443.00f)
            curveTo(77.84f, 437.26f, 72.60f, 431.99f, 67.00f, 425.82f)
            curveTo(61.40f, 419.65f, 55.47f, 412.47f, 50.57f, 406.00f)
            curveTo(45.68f, 399.53f, 41.98f, 394.17f, 37.65f, 387.00f)
            curveTo(33.32f, 379.83f, 28.26f, 370.50f, 24.60f, 363.00f)
            curveTo(20.95f, 355.50f, 18.50f, 349.67f, 15.70f, 342.00f)
            curveTo(12.90f, 334.33f, 9.99f, 325.33f, 7.81f, 317.00f)
            curveTo(5.62f, 308.67f, 3.94f, 300.67f, 2.60f, 292.00f)
            curveTo(1.27f, 283.33f, 0.13f, 275.50f, -0.22f, 265.00f)
            curveTo(-0.57f, 254.50f, 0.01f, 238.00f, 0.50f, 229.00f)
            curveTo(0.99f, 220.00f, 1.52f, 218.00f, 2.70f, 211.00f)
            curveTo(3.89f, 204.00f, 5.80f, 194.33f, 7.62f, 187.00f)
            curveTo(9.45f, 179.67f, 11.33f, 173.67f, 13.66f, 167.00f)
            curveTo(15.98f, 160.33f, 17.91f, 154.83f, 21.58f, 147.00f)
            curveTo(25.26f, 139.17f, 30.32f, 129.00f, 35.69f, 120.00f)
            curveTo(41.05f, 111.00f, 48.78f, 99.83f, 53.76f, 93.00f)
            curveTo(58.75f, 86.17f, 60.83f, 84.17f, 65.60f, 79.00f)
            curveTo(70.37f, 73.83f, 76.83f, 67.21f, 82.39f, 62.00f)
            curveTo(87.96f, 56.79f, 93.73f, 51.93f, 99.00f, 47.72f)
            curveTo(104.27f, 43.51f, 108.83f, 40.21f, 114.00f, 36.71f)
            curveTo(119.17f, 33.22f, 123.83f, 30.26f, 130.00f, 26.76f)
            curveTo(136.17f, 23.26f, 143.83f, 19.05f, 151.00f, 15.72f)
            curveTo(158.17f, 12.39f, 166.17f, 9.26f, 173.00f, 6.78f)
            curveTo(179.83f, 4.30f, 188.17f, 1.89f, 192.00f, 0.84f)
            curveTo(195.83f, -0.21f, 194.17f, 0.29f, 196.00f, 0.47f)
            close()
            moveTo(155.00f, 52.19f)
            curveTo(148.33f, 56.08f, 141.00f, 59.94f, 135.00f, 63.84f)
            curveTo(129.00f, 67.75f, 123.83f, 71.80f, 119.00f, 75.64f)
            curveTo(114.17f, 79.48f, 111.06f, 82.00f, 106.00f, 86.89f)
            curveTo(100.94f, 91.78f, 94.54f, 97.98f, 88.65f, 105.00f)
            curveTo(82.75f, 112.02f, 75.13f, 122.50f, 70.62f, 129.00f)
            curveTo(66.12f, 135.50f, 64.45f, 138.83f, 61.64f, 144.00f)
            curveTo(58.83f, 149.17f, 56.26f, 154.33f, 53.78f, 160.00f)
            curveTo(51.29f, 165.67f, 48.76f, 172.17f, 46.74f, 178.00f)
            curveTo(44.72f, 183.83f, 43.01f, 189.83f, 41.67f, 195.00f)
            curveTo(40.33f, 200.17f, 39.71f, 203.00f, 38.70f, 209.00f)
            curveTo(37.69f, 215.00f, 36.29f, 224.00f, 35.63f, 231.00f)
            curveTo(34.98f, 238.00f, 34.74f, 244.17f, 34.77f, 251.00f)
            curveTo(34.79f, 257.83f, 34.97f, 264.33f, 35.78f, 272.00f)
            curveTo(36.58f, 279.67f, 38.10f, 289.50f, 39.59f, 297.00f)
            curveTo(41.08f, 304.50f, 42.51f, 310.00f, 44.72f, 317.00f)
            curveTo(46.93f, 324.00f, 49.86f, 332.00f, 52.85f, 339.00f)
            curveTo(55.84f, 346.00f, 59.17f, 352.67f, 62.64f, 359.00f)
            curveTo(66.10f, 365.33f, 69.82f, 371.33f, 73.66f, 377.00f)
            curveTo(77.50f, 382.67f, 81.09f, 387.52f, 85.65f, 393.00f)
            curveTo(90.21f, 398.48f, 95.61f, 404.49f, 101.00f, 409.87f)
            curveTo(106.39f, 415.26f, 112.50f, 420.76f, 118.00f, 425.33f)
            curveTo(123.50f, 429.89f, 128.33f, 433.44f, 134.00f, 437.27f)
            curveTo(139.67f, 441.10f, 145.50f, 444.77f, 152.00f, 448.30f)
            curveTo(158.50f, 451.82f, 165.83f, 455.41f, 173.00f, 458.42f)
            curveTo(180.17f, 461.43f, 188.17f, 464.23f, 195.00f, 466.37f)
            curveTo(201.83f, 468.51f, 207.67f, 469.94f, 214.00f, 471.27f)
            curveTo(220.33f, 472.59f, 225.33f, 473.57f, 233.00f, 474.34f)
            curveTo(240.67f, 475.10f, 252.33f, 475.73f, 260.00f, 475.87f)
            curveTo(267.67f, 476.02f, 272.33f, 475.77f, 279.00f, 475.19f)
            curveTo(285.67f, 474.61f, 293.50f, 473.52f, 300.00f, 472.39f)
            curveTo(306.50f, 471.25f, 311.83f, 470.06f, 318.00f, 468.39f)
            curveTo(324.17f, 466.72f, 331.33f, 464.38f, 337.00f, 462.37f)
            curveTo(342.67f, 460.36f, 346.83f, 458.69f, 352.00f, 456.35f)
            curveTo(357.17f, 454.01f, 362.83f, 451.18f, 368.00f, 448.34f)
            curveTo(373.17f, 445.49f, 378.17f, 442.44f, 383.00f, 439.26f)
            curveTo(387.83f, 436.08f, 390.97f, 434.12f, 397.00f, 429.25f)
            curveTo(403.03f, 424.37f, 413.49f, 415.37f, 419.20f, 410.00f)
            curveTo(424.91f, 404.63f, 427.25f, 401.67f, 431.28f, 397.00f)
            curveTo(435.30f, 392.33f, 439.34f, 387.50f, 443.35f, 382.00f)
            curveTo(447.36f, 376.50f, 452.12f, 369.17f, 455.33f, 364.00f)
            curveTo(458.53f, 358.83f, 460.17f, 355.33f, 462.60f, 351.00f)
            curveTo(462.07f, 350.88f, 465.10f, 349.09f, 461.00f, 350.65f)
            curveTo(456.90f, 352.22f, 444.83f, 357.79f, 438.00f, 360.38f)
            curveTo(431.17f, 362.96f, 426.17f, 364.52f, 420.00f, 366.19f)
            curveTo(413.83f, 367.87f, 407.67f, 369.28f, 401.00f, 370.42f)
            curveTo(394.33f, 371.57f, 386.67f, 372.52f, 380.00f, 373.08f)
            curveTo(373.33f, 373.63f, 366.83f, 373.70f, 361.00f, 373.75f)
            curveTo(355.17f, 373.79f, 350.83f, 373.75f, 345.00f, 373.34f)
            curveTo(339.17f, 372.92f, 332.33f, 372.23f, 326.00f, 371.24f)
            curveTo(319.67f, 370.25f, 312.67f, 368.73f, 307.00f, 367.39f)
            curveTo(301.33f, 366.05f, 299.50f, 365.90f, 292.00f, 363.20f)
            curveTo(284.50f, 360.50f, 270.00f, 354.82f, 262.00f, 351.19f)
            curveTo(254.00f, 347.56f, 249.33f, 344.57f, 244.00f, 341.41f)
            curveTo(238.67f, 338.25f, 234.50f, 335.39f, 230.00f, 332.21f)
            curveTo(225.50f, 329.03f, 221.78f, 326.36f, 217.00f, 322.32f)
            curveTo(212.22f, 318.28f, 205.38f, 311.89f, 201.33f, 308.00f)
            curveTo(197.27f, 304.11f, 196.30f, 303.17f, 192.68f, 299.00f)
            curveTo(189.06f, 294.83f, 184.74f, 290.33f, 179.60f, 283.00f)
            curveTo(174.45f, 275.67f, 166.94f, 264.50f, 161.79f, 255.00f)
            curveTo(156.65f, 245.50f, 151.91f, 234.00f, 148.73f, 226.00f)
            curveTo(145.55f, 218.00f, 144.39f, 213.17f, 142.71f, 207.00f)
            curveTo(141.03f, 200.83f, 139.85f, 196.17f, 138.65f, 189.00f)
            curveTo(137.46f, 181.83f, 136.17f, 170.83f, 135.54f, 164.00f)
            curveTo(134.92f, 157.17f, 134.88f, 154.00f, 134.90f, 148.00f)
            curveTo(134.93f, 142.00f, 135.22f, 134.17f, 135.69f, 128.00f)
            curveTo(136.16f, 121.83f, 136.75f, 117.00f, 137.75f, 111.00f)
            curveTo(138.74f, 105.00f, 140.01f, 98.33f, 141.64f, 92.00f)
            curveTo(143.28f, 85.67f, 145.25f, 79.33f, 147.54f, 73.00f)
            curveTo(149.84f, 66.67f, 154.15f, 57.47f, 155.40f, 54.00f)
            curveTo(156.64f, 50.53f, 155.13f, 52.80f, 155.00f, 52.19f)
            close()
        }
    }.build()
}

private val AppIconBackgroundBrush = Brush.linearGradient(
    colors = listOf(Color(0xFF080B12), Color(0xFF160E2A), Color(0xFF241344)),
    start = Offset(Float.POSITIVE_INFINITY, 0f),
    end = Offset(0f, Float.POSITIVE_INFINITY),
)

@Composable
fun SayonaraAppIcon(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    contentDescription: String? = null,
) {
    val shape = RoundedCornerShape(size * 0.24f)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(AppIconBackgroundBrush),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = SayonaraMoonIcon,
            contentDescription = contentDescription,
            tint = Color(0xFFF4F5F7),
            modifier = Modifier
                .fillMaxSize()
                .padding(size * 0.2f),
        )
    }
}
