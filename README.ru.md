# Twinbox

[English](README.md) · **Русский** · [简体中文](README.zh.md)

[Сайт](https://twinbox.yukh.net/ru/) · [Документация](https://twinbox.yukh.net/ru/docs/) · [История версий](CHANGELOG.ru.md)

Лёгкий плеер IPTV, SMB и DLNA для Android TV и телефонов Android.

Исходный код приложения и сервера облачного резервного копирования открыт
под лицензией [Apache 2.0](LICENSE). В этом репозитории опубликованы исходники
Twinbox **26.12.21.125**.

- IPTV. Добавляйте плейлисты по ссылке (M3U, Xtream или `get.php` провайдера).
  Поддерживаются группы, номера и логотипы каналов, а также программа XMLTV.
- SMB. Подключайте сервер по адресу, логину и паролю, открывайте общие папки
  и добавляйте их в избранное. Поддерживаются перемотка через HTTP Range
  и продолжение просмотра с места остановки.
- DLNA / UPnP. Находите медиасерверы в локальной сети и просматривайте их папки.
- Через пункт **Открыть ссылку** можно воспроизводить медиа по HTTP и HTTPS,
  включая HLS, а также потоки RTSP по TCP.
  [Воспроизведение по сети](https://twinbox.yukh.net/ru/docs/#network-media).
- Интерфейс рассчитан на управление пультом. Поддерживаются OK, стрелки, CH± и BACK.

## Принципы разработки

Чтобы Twinbox оставался лёгким, набор функций фиксирован. Мы исправляем
только ошибки в существующих функциях.

[Сообщить об ошибке на GitHub](https://github.com/yukh975/twinbox/issues/new?template=bug_report.yml).

## Установка

Twinbox доступен участникам [закрытого тестирования в Google Play](https://twinbox.yukh.net/ru/#alpha).
Вступите в тест и выберите тот же аккаунт Google на телефоне или Android TV.
Установка и обновление приложения (`net.yukh.twinbox`) выполняются через Google Play.

## Сборка из исходников

Понадобятся OpenJDK 17, Android SDK Platform 36 и Build Tools 35.0.0.
Чтобы собрать отладочный APK с настройками Google Play, выполните команду

```sh
./gradlew :app:assembleDebug -PplayBuild=true -PappBuildDate=26.12.21 -PappBuildNumber=125
```

Для F-Droid доступна [отдельная инструкция по сборке](docs/fdroid/build.md).

## Проверка подписи

Отпечаток SHA-256 сертификата подписи версии 123 из Google Play на Android 11

`aa2198c99f684577363c2c3698e954e7e098e22ff26fed19089c3ef56c1540bf`

У локальной отладочной сборки другой ключ подписи. Установить её поверх версии из Google Play нельзя.

## Наши проекты

- [TermiPort](https://termiport.com/ru/)
- [3X-UI Manager](https://yukh.net/3x-ui-manager/)
- [Конвертер валют](https://f-droid.org/packages/net.yukh.currency/)
- [Руководство по 3X-UI](https://github.com/yukh975/3X-UI-Manual)
- [netadm.pro](https://netadm.pro)
