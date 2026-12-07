# Выпуск релиза GigaGym

Приложение проверяет обновления через GitHub Releases: `UpdateManager` читает
`GET https://api.github.com/repos/Nezerkill/GigaGym/releases/latest`, выбирает
первый `.apk` из вложений и сравнивает `versionName` тега с установленной
версией. Поэтому релиз должен быть опубликован (не draft и не prerelease), а
тег — в формате `vX.Y.Z`.

## 1. Поднять версию

В `app/build.gradle.kts`:

```kotlin
versionCode = 2        // строго больше предыдущего
versionName = "1.1.0"  // без префикса v
```

`versionName` должен совпадать с тегом без `v`. Клиент также проверяет, что
`versionCode` в APK строго больше установленного, иначе блокирует установку.

## 2. Подпись

Обновление устанавливается поверх приложения только с **той же подписью**, что
у уже установленного APK: `AndroidApkVerifier` сравнивает набор сертификатов.
Текущая release-сборка подписывается локальным `signingConfigs.localRelease`
(debug-keystore) — этого достаточно для тестового релиза и установки на
устройство, где стоит такая же сборка.

Для публикации постоянным пользователям нужен стабильный upload-keystore:
сохраните его и пароли вне репозитория. Смена ключа делает автообновление
невозможным — потребуется чистая переустановка.

## 3. Собрать и проверить APK

```bash
./gradlew --no-daemon --no-parallel -Pksp.incremental=false \
  testDebugUnitTest assembleDebug lintDebug :app:assembleRelease

apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
```

В выводе `apksigner` проверьте пакет `ru.gigagym.app`; версию можно посмотреть
через `aapt dump badging` или `apkanalyzer manifest print`. Сохраните
SHA-256 — он понадобится для сверки с digest на GitHub.

## 4. Опубликовать релиз

```bash
git tag v1.1.0
git push origin main
git push origin v1.1.0

cp app/build/outputs/apk/release/app-release.apk GigaGym-1.1.0.apk
gh release create v1.1.0 GigaGym-1.1.0.apk \
  --repo Nezerkill/GigaGym \
  --title "GigaGym 1.1.0" \
  --notes "Что изменилось..."
```

Требования к релизу:

- тег `vX.Y.Z`, `versionName` без `v`, `versionCode` возрастает;
- вложение с расширением `.apk` (имя `GigaGym-X.Y.Z.apk` — по соглашению);
- релиз не draft и не prerelease, иначе `/releases/latest` его не вернёт;
- GitHub сам считает digest ассета (`sha256:...`) — приложение сверит его,
  если поле присутствует в ответе API. Если digest отсутствует, остаются
  проверки package/versionCode/подписи.

Если `git push` или `gh` не проходят (нет авторизации, тег занят), не форсить:
остановиться и сообщить точную команду и ошибку.

## 5. Проверить обновление

```bash
gh release view v1.1.0 --repo Nezerkill/GigaGym
```

Убедитесь, что APK есть во вложениях и релиз опубликован. На устройстве со
старой версией:

1. «Настройки → О приложении» → «Проверить обновления»;
2. «Скачать» — появится прогресс, загрузку можно отменить;
3. «Установить» — системный установщик; при первом запуске разрешите установку
   из этого источника и повторите;
4. после установки версия в настройках совпадает с тегом.

Тихая проверка выполняется при запуске, но не чаще раза в 24 часа (отметка в
prefs `gigagym_update`); при ошибке она ничего не показывает. Ручная проверка
троттлинг игнорирует.
