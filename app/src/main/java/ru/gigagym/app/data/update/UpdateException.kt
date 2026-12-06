package ru.gigagym.app.data.update

import java.io.IOException

/** Ошибка проверки обновлений; [message] уже готов к показу пользователю. */
class UpdateException(message: String) : IOException(message)
