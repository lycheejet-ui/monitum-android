package com.monitum.app.data.local.entity

enum class TaskPriority(val level: Int) {
    LOW(0),
    NORMAL(1),
    HIGH(2),
    URGENT(3);

    companion object {
        fun fromLevel(level: Int): TaskPriority =
            entries.firstOrNull { it.level == level } ?: NORMAL
    }
}
