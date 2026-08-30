# Day 15 — Transitions: аудит и план рефакторинга

> Ветка: `love/day_15`, коммиты `74d2888` (TransitionGuard) и `c94b73c` (Arbiter LLM).
> Метод: 4 независимых прохода по коду (correctness / architecture / llm-design / data+ui),
> каждая находка отдельно проверена на опровержение. Все находки ниже подтверждены чтением кода.
>
> **Статус: этапы 0–8 выполнены** (7b отклонён, §15). Разделы 1-3 описывают состояние **до**
> правок и оставлены как есть — это карта того, что чинилось. Журналы этапов — §7–§17.
> Осталось единственное: **B1**, бюджет контекстного окна в токенах (§18).

---

## 1. Карта модуля

| Файл | Строк | Что делает |
|---|---:|---|
| `presentation/TransitionViewModel.kt` | 1044 | **всё**: промпты, регекспы, машина состояний, арбитр, инварианты, память, стриминг, Room, мапперы, шаринг файлов |
| `presentation/TransitionScreen.kt` | 801 | Compose UI |
| `presentation/TransitionUiState.kt` | 118 | UI-состояние **+ доменные модели** (`TaskState`, `TaskData`, `ChatMessage`, события) |
| `domain/TransitionGuard.kt` | 77 | топология переходов |
| `domain/Invariant.kt` | 55 | `Invariant` + `InvariantChecker` |
| `domain/LlmCallLog.kt` | 74 | лог вызовов + `LogExporter` |
| `db/Daos.kt` / `Entities.kt` / `TransitionDatabase.kt` | 82 / 66 / 22 | Room |
| `api/TransitionApi.kt` / `api/dto/TransitionDto.kt` | 77 / 36 | Ktor SSE к Anthropic |
| `memory/InvariantExtractor.kt` | 58 | извлечение профиля/рабочего контекста |
| `di/TransitionModule.kt` | 37 | Koin |
| **Итого** | **2547** | тестов — **0** |

**Что реально нового в дне 15** (остальное — перенос из day-14, ~65% ViewModel):
`TransitionGuard`, `systemArbiter`, `callArbiterAndTransition`/`callSilent`,
теги `[PLAN_SUBMITTED]`/`[VALIDATION_SUBMITTED]`/`[VERDICT:]`, `RejectedTransitionEvent`,
персистентный `hasPlan`. ≈200 строк.

---

## 2. Что сделано хорошо — сохранить при рефакторинге

Это не вежливость, это список инвариантов рефакторинга. Каждый пункт должен пережить переезд.

### 2.1. Арбитр изолирован **конструкцией**, а не просьбой в промпте
`TransitionViewModel.kt:231-265` + `:621-629`

`systemArbiter(task, plan, invariants)` физически не принимает историю диалога, а `callSilent`
отправляет один stub-месседж. «Просто сделай уже», накопленное социальное давление, любой
джейлбрейк в чате — структурно не могут дойти до аппрувера. Это правильная форма approval-гейта:
защита в сигнатуре функции, а не в тексте промпта.

**Требование к рефакторингу:** извлечённый `Arbiter` обязан иметь сигнатуру
`approve(task, plan, invariants)` — **без** параметра с историей сообщений.

### 2.2. Агенты эмитят нейтральные теги и не знают маршрута
`TransitionViewModel.kt:126-131`

Планировщику сказано: «`[PLAN_SUBMITTED]`, и больше ничего. Ты не знаешь и не управляешь тем,
что происходит дальше». Валидатор так же не знает про `DONE`. Модель **не может назвать целевое
состояние**, а значит не может себя туда уговорить. Model proposes, code disposes — правильный
раздел ответственности.

### 2.3. Отказ в переходе всегда виден пользователю
`TransitionViewModel.kt:350-359`, `:365-375` → `TransitionScreen.kt:297`

Каждый провал гарда порождает `RejectedTransitionEvent` с причиной и рисуется баннером.
Типичная болезнь агентных систем — отказ, неотличимый от «ничего не произошло». Здесь пользователь
всегда узнаёт, почему прогресс встал. Именно поэтому половина багов ниже вообще диагностируема с экрана.

### 2.4. Топология переходов — данные, а не control flow
`domain/TransitionGuard.kt:26-63`

`TRANSITIONS: Map<TaskState, List<TaskState>>` + `validate()` возвращает sealed `TransitionResult`
с человекочитаемой причиной, которая **генерируется из той же таблицы** и потому не может ей
противоречить. Единственный юнит-тестируемый как есть кусок модуля.

### 2.5. `MessageType` отделён от `role`
`TransitionUiState.kt:20-32`, `TransitionViewModel.kt:800-801`

`role` остаётся валидной ролью Anthropic API, `MessageType` несёт намерение отрисовки.
`AUTO_TRIGGER` хранится и уходит в модель, но не показывается. Более слабый дизайн изобрёл бы
`role = "system_trigger"` и получил 400 от API. `toApiDto()` — единственная точка сужения к wire-формату.

### 2.6. Полная наблюдаемость каждого вызова
`domain/LlmCallLog.kt:8-74`

Пишется **фактический** system prompt и **фактический** список сообщений (не реконструкция),
сырой ответ до `stripTags`, токены, результаты код-чеков инвариантов; `LogExporter.format` —
чистая функция `List<LlmCallLog> -> String`. Для системы, поведение которой определяется регекспом
по тексту модели, это самая ценная инфраструктура в модуле.

### 2.7. `hasPlan` — персистентное состояние, а не эвристика
`db/Entities.kt:16-28`, `Daos.kt:22-30`

День 14 восстанавливал флаг как `plan.isNotEmpty() && state == PLANNING`. День 15 хранит колонку.
Замена вывода на явное состояние для флага, который гейтит переход — правильный ход.

### 2.8. Защитное декодирование персистентных данных
`TransitionViewModel.kt:1035`, `:986-987`

`runCatching { MessageType.valueOf(type) }.getOrDefault(CHAT)` и `decodeList` с фолбэком —
битая строка портит одно сообщение, а не путь загрузки.
*(Единственное неприкрытое место — `TaskState.valueOf(state)` на `:1008`.)*

### 2.9. `updateMemory` мержит внутри редьюсера
`TransitionViewModel.kt:787-793`

Читает `current.profileFields` из параметра лямбды, а не из снапшота, взятого до двух LLM-вызовов.
Это **правильный паттерн**, к которому надо привести все остальные пути (см. 3.6).

---

## 3. Проблемы

Формат: `severity` · где · что · чем грозит.

### БЛОКЕРЫ — ломают работу приложения

#### B1. `takeLast(WINDOW_SIZE)` может отдать контекст, начинающийся с `assistant` → жёсткий 400
`TransitionViewModel.kt:811-814` (`WINDOW_SIZE = 10` на `:53`)

```kotlin
else -> all.filter { it.phase == task.state.name }.takeLast(WINDOW_SIZE).map { it.toApiDto() }
```

Messages API требует, чтобы **первое** сообщение было `role = "user"`, и чтобы роли чередовались;
нарушение — `400 invalid_request_error`. Проверки роли в срезе нет нигде.

- Фазы чередуются user/assistant с user. При ≥11 сообщений в фазе, если 11-е с конца — assistant,
  запрос падает. При строгом чередовании это **6-й пользовательский ход внутри одной фазы**.
- Паритет дополнительно сдвигают сообщения с `role = "user"`, которые пишет код:
  `AUTO_TRIGGER` (`:520`), `INVARIANT_VIOLATION` (`:490`), `ARBITER_VERDICT` (`:581`, `:595`) —
  два подряд `user` тоже дают 400. После отказа арбитра пользователь отвечает → `user, user`.
- Ветка VALIDATION (`:806-810`) режет `execMsgs` так же без проверки, а `valMsgs` не режет вообще —
  при повторных откатах VALIDATION↔EXECUTION контекст растёт без границы при `maxTokens = 2048`.

**Последствие:** длинный PLANNING — ровно то поведение, которого требует промпт («получи ЯВНЫЕ
ответы на ключевые вопросы», `:114-118`) — упирается в `Exception("API error 400")`
(`TransitionApi.kt:48-49`) в сыром снекбаре, и каждая следующая отправка падает так же.

#### B2. Любая сетевая ошибка при извлечении памяти роняет приложение
`TransitionViewModel.kt:769-795`

`updateMemory` вызывает две LLM-операции в голом `viewModelScope.launch` без `try/catch`.
`InvariantExtractor.updateFromChat` → `api.complete` (`TransitionApi.kt:70-76`) —
`.onEach{}.collect()` **без `.catch`**, а `TransitionApi.kt:48-49` явно бросает на не-2xx.
Ни `CoroutineExceptionHandler`, ни кастомного скоупа в проекте нет (проверено грепом).

Один 429/500/таймаут — и процесс падает. Вызывается после **каждого** пользовательского хода
(`:452`), причём это два самых частых сетевых вызова в потоке.

То же незащищённое место: `loadFromDb` (`:271`), апсерты инвариантов (`:728`), retry-insert (`:496`),
`resetTask` (`:922`), корутина арбитра (`:554-615`).
*(Контрпример: `streamResponse` защищён `.catch` на `:905`, а `messageDao.insert` внутри
`onCompletion` — апстрим для этого `.catch`, поэтому тоже прикрыт.)*

#### B3. Отказ арбитра создаёт неразрешимый тупик: «план принят» + «план ещё не сформирован»
`TransitionViewModel.kt:602-612` × `:364-376` × `:677-679`

1. Арбитр отклоняет → `task.copy(hasPlan = false)` и запись в БД (`:602-612`). План при этом **остаётся**.
2. Единственное место, которое ставит `hasPlan = true` — разбор свежего тега `[PLAN:]` (`:656`).
   Но промпт запрещает планировщику эмитить что-либо, кроме `[PLAN_SUBMITTED]`, при подтверждении (`:128-131`).
3. Пользователь пишет «продолжаем» → `[PLAN_SUBMITTED]` → `callArbiterAndTransition` без проверки `hasPlan`
   (комментарий `:674-676` объявляет это осознанным решением).
4. Арбитр получает **непустой устаревший план** (`:555`) и легитимно отвечает `[VERDICT: OK]`.
5. В чат и БД пишется «✅ Арбитр: план принят. Передаю на выполнение.» (`:581-588`).
6. `executeTransition` → Guard 2 → отказ с текстом **«план ещё не сформирован»** (`:366-375`).

Каждая попытка стоит реального вызова LLM. `hasPlan = false` персистится, перезапуск не помогает —
только полный сброс. Учитывая B5 (сетевой сбой = отказ), в это состояние попадают на ровном месте.

Тот же тупик воспроизводится после отката EXECUTION→PLANNING: `else -> task.copy(state = to)` (`:390`)
сохраняет `plan`, но `hasPlan` остался `false` с момента входа в EXECUTION (`:388`).

#### B4. Управляющие теги напечатаны в промптах — модель, повторяя инструкцию, дёргает машину состояний
`TransitionViewModel.kt:123`, `:134-141`, `:206`, `:263-264`

Каждый распознаваемый парсером тег присутствует **дословно** в системном промпте той же модели.
`handleTags` (`:653`) и `parseAndSaveInvariants` (`:702`) сканируют **весь** сырой ответ —
без ограничения по позиции, без исключения ```-блоков, без «не более одного тега на ответ».

- **Самое опасное — `[INV:]`, у него нет никакого гейта.** Четыре примера в промпте (`:138-141`)
  парсятся идеально. Планировщик, пересказавший пользователю формат инварианта, **навсегда**
  установит четыре инварианта, включая `no_network` с `FORBIDDEN=Retrofit,OkHttp,Ktor`.
- `[PLAN:]` частично прикрыт: план становится «настоящим» только после `[PLAN_SUBMITTED]` →
  арбитра, а плейсхолдер `шаг 1|шаг 2|шаг 3` — ровно то, что должен зарубить критерий
  «КОНКРЕТНОСТЬ» (`:251`). Остаточный риск — правдоподобно выглядящий пересказанный план
  и `hasPlan = true`, переключающий подсказку в UI.
- Валидатор, процитировавший свою инструкцию отката (`:206`), запустит настоящий откат.

#### B5. Транспортная ошибка арбитра неотличима от содержательного отказа — ни пользователю, ни в логе
`TransitionViewModel.kt:621-628`, `:575-577`, `:594`, `:602-612`

```kotlin
.catch { /* silent — arbiter errors surface as REJECTED with fallback reason */ }
```

`callSilent` глотает всё и возвращает `""`. `VERDICT_TAG.find("")` → `null` → **та же ветка**,
что и настоящий `[VERDICT: REJECTED]`: фолбэк-текст «Не удалось получить ответ от арбитра»
и деструктивная запись `hasPlan = false` в БД.

- `error` в `TransitionUiState` на этом пути **не выставляется никогда**.
- `LogExporter` пропускает пустой ответ (`LlmCallLog.kt:54`) — в экспортированном логе вызов
  ARBITER стоит **без вывода и без ошибки**. Разбор постфактум невозможен.
- Пользователю сообщают «уточните детали» про план, который никто не оценивал, и наказывают
  сбросом `hasPlan` (→ B3).
- Сюда же попадает валидный ответ без скобок (`VERDICT: OK`) и обрезанный по `maxTokens = 256` (`:568`)
  ответ, если Haiku начнёт с преамбулы.

Fail-closed здесь **правильно** (непроверенный план не должен уходить в EXECUTION) — неправильно то,
что три разных исхода схлопнуты в один.

#### B6. Один `onDone` может запустить два стрима — второй убивает первый, шаг плана пропадает
`TransitionViewModel.kt:450-454`, `:848`

`onDone` последовательно вызывает `handleTags` → может запустить `sendAutoTrigger` (`:648`),
затем `enforceInvariants` → может запустить `sendChatMessage(isRetry = true)` (`:499`).
Обе ветки уходят в `streamResponse`, первая строка которого — `streamingJob?.cancel()`.

Возражение «`Main.immediate`, значит гонки нет» не спасает: **каждая ветка суспендится на
`messageDao.insert`** (`:521` и `:497`) *до* `streamResponse`. Обе резюмятся после завершения текущей
джобы, и та, что дошла до `streamResponse` второй, отменяет свежеустановленный `streamingJob` первой.

Достижимо в EXECUTION — единственной фазе, где одновременно работают обработка `[STEP DONE]`
и проверка инвариантов. Итог: **шаг N+1 уже лежит в `done`, его триггер уже в БД и в контексте,
а работа по нему не произведена никогда**. `onCompletion` видит `cause != null` и выбрасывает
накопленный текст (`:901-903`).

#### B7. У цикла EXECUTION нет терминального условия в коде
`TransitionViewModel.kt:640-650`, `:747-751`

```kotlin
val hasNextStep = nextTask != null && nextTask.state == EXECUTION
        && nextTask.step <= nextTask.total && !NEXT_TAG.containsMatchIn(rawText)
```

`else` нет. Ветки «`step > total` → VALIDATION» нет нигде. Решение о завершении полностью
делегировано модели (`:181` — «просьба», не гарантия).

- Модель эмитит только `[STEP DONE]` без `[NEXT: VALIDATION]` → задача застревает на
  `step = total + 1`, `current = ""`, без спиннера, без баннера, без ошибки.
  Плохое значение **персистится** (`:753`) и переживает перезапуск.
- Панель рисует «Шаг 6/5: » с пустым названием (`TransitionScreen.kt:432`).
- Ручного управления в UI нет вообще (только send/stop/reset/share) — выход лишь напечатать что-то,
  но системный промпт уже собирается как «Текущий шаг 6/5: » с пустым `current` (`:165`).
- Симметричный провал так же не защищён: `[NEXT: VALIDATION]` на шаге 2 из 5 сработает —
  `executeTransition` **никогда не сравнивает `step` с `total`**.

Прямое нарушение принципа, записанного в `TransitionGuard.kt:22`:
*«transition logic is deterministic code, not a "request" to the LLM»*.

#### B8. Цикл доработки VALIDATION↔EXECUTION не ограничен, и причина доработки до исполнителя не доходит
`TransitionViewModel.kt:692-698`, `:379`, `:381-389`, `:408`

`[NEXT: EXECUTION reason=...]` парсится, `reason` кладётся в `TransitionEvent` — и **`transitionEvents`
не рендерится нигде** (см. C1). В сам EXECUTION причина не попадает:
`systemExecution` (`:151-184`) не имеет параметра `reason`, авто-триггер (`:408`) его не передаёт,
а `buildContextMessages` (`:812`) фильтрует по фазе, отрезая сообщение валидатора.

Плюс вход в EXECUTION **всегда** сбрасывает прогресс: `step = 1`, `done = emptyList()` (`:381-389`) —
даже когда это доработка, а не новый план.

Каждое состояние цикла входит через `sendAutoTrigger` без участия пользователя. Исполнитель получает
**строго меньше** информации, чем прогон, который только что завалили. Сходимость случайна.
Счётчика откатов нет. Результат — приложение, жгущее N+1 вызовов за круг бесконечно.

---

### C. Архитектура

#### C1. Вся фича «баннер успешного перехода» — мёртвый код, регрессия против day-14
`TransitionScreen.kt:633` · `TransitionViewModel.kt:405`, `:416`

`TransitionEventBanner` определён, но **нигде не вызывается** (греп по модулю: только объявление).
`state.transitionEvents` накапливается и никогда не рисуется. `dismissTransitionEvent` недостижим.

День 14 это рендерил: `day-14-invariants/.../InvariantScreen.kt:305` —
`items(state.transitionEvents, key = { it.id }) { TransitionEventBanner(...) }`.
Осиротевший заголовок секции `TransitionScreen.kt:488-492` («Day 14: invalid transitions were
silently ignored. Day 15: every rejected attempt surfaces here») висит **над пустотой** — блок
`items(...)` потерян при правке.

В модуле, чья тема — **видимые** переходы состояний, пользователь не видит ни одного перехода
и ни одного отката. `TransitionEvent.reason`, вытащенный из `[NEXT: X reason=...]`, захватывается
и выбрасывается.

#### C2. `TransitionViewModel` — god object на 16 секций
`TransitionViewModel.kt:39`

Комментарии `// ──` самого автора уже размечают 16 швов:

| Ответственность | Строки |
|---|---|
| Промпты | 55-61, 81-265, 820-836 |
| Лексикон тегов + парсинг | 65-77, 701-745, 967-982 |
| Оркестрация / машина состояний | 341-414, 633-699, 747-765, 515-535 |
| Арбитр | 548-629 |
| Энфорсмент инвариантов + retry | 458-513 |
| Извлечение памяти | 769-795 |
| Транспорт + логирование вызовов | 50, 840-910, 914-918 |
| Персистентность | 274-290, 984-987, 993-1043 |
| Оконный контекст | 799-816 |
| Android-шаринг / сброс | 920-961 |
| UI-плamбинг | 294-311, 416-434, 963 |

Ни одну часть агента нельзя выполнить или проверить, не подняв Android-ViewModel с 5 DAO
и живым HTTP-клиентом.

#### C3. Domain импортирует presentation
`domain/TransitionGuard.kt:3` — `import com.berg.airapp.day15.presentation.TaskState`

Это **единственный** импорт в файле, и весь доменный тип параметризован presentation-энумом
(`TransitionUiState.kt:10`). У `domain/LlmCallLog.kt:3` та же болезнь в сторону `api.dto.MessageDto`.

KDoc на `TransitionGuard.kt:6-7` утверждает, что топология «живёт здесь, в domain-слое» — ровно над
импортом, который это опровергает. Структурно ничего не мешает: модуль один, source-set один.

#### C4. Машина состояний размазана по пяти местам
`TransitionViewModel.kt:350`, `:364-376`, `:677-680`, `:380-391`, `:747-765`

Чтобы ответить «что управляет переходом PLANNING→EXECUTION», надо прочитать пять несвязанных мест:
таблицу в domain, `hasPlan`-проверку в VM, роутинг арбитра в `handleTags`, блок сброса полей
в `executeTransition` и арифметику шагов в `advanceStep` (у последней вообще нет гарда).

Следствия:
- **Сырой `[NEXT: EXECUTION]` (`:692-697`) обходит арбитра полностью** — единственный переход,
  ради контроля которого существует день 15, гейтится только Guard 1 + Guard 2, если `hasPlan` уже `true`.
  Причина: `NEXT_TAG` матчится безусловно в любой фазе (`:692`), хотя промпту `[NEXT:]` описан
  только для VALIDATION/EXECUTION (`:181`, `:206`).
- `TransitionGuard.isRollback` (`TransitionGuard.kt:66-68`) **никогда не вызывается**, а живая копия
  той же логики — `TransitionEvent.isRollback` (`TransitionUiState.kt:73-76`). Два источника правды,
  один мёртвый.
- Вход в задачу вообще не проходит через машину: `startTask` (`:315-326`) конструирует
  `TaskData(state = PLANNING)` напрямую, поэтому строка `IDLE to listOf(PLANNING)` в `TRANSITIONS` не используется.

#### C5. Нет репозитория: 5 DAO в VM и один и тот же 8-аргументный вызов в четырёх местах
`TransitionViewModel.kt:42-46`, `:394-403`, `:603-612`, `:658-667`, `:753-762`

Мапперы живут приватными расширениями в VM (`:993-1043`), JSON-кодек там же (`:984-987`),
Koin-строка — `TransitionViewModel(get(), get(), get(), get(), get(), get(), get())` (`TransitionModule.kt:35`).

Риск «забыть одну копию» демонстрируется прямо в этом файле: копия на `:603-612` хардкодит
`hasPlan = false`, остальные три передают `newTask.hasPlan`. Здесь это верно — но проверяется
только глазами по четырём местам. Именно так добавлялся `hasPlan` в этом дне.

#### C6. Android-типы внутри ViewModel
`TransitionViewModel.kt:920`, `:935-960`

`shareLog(context: Context)` делает `File` / `writeText` / `FileProvider.getUriForFile` / `startActivity`;
`resetTask(context: Context? = null)` чистит `cacheDir`. Оба получают `LocalContext.current`
(`TransitionScreen.kt:81`, `:118`, `:256`).

- Обе функции недостижимы из JVM-теста.
- У модуля day-15 **нет своего `AndroidManifest.xml`**; authority `${applicationId}.fileprovider`
  объявлен в `app/src/main/AndroidManifest.xml:32`, а `app/src/main/res/xml/file_provider_paths.xml`
  до сих пор комментирует себя как «exported from Day 14 Invariant Agent». Модуль выглядит
  самодостаточным, а зависит от манифеста чужого модуля — сломается только в рантайме.
- `Context? = null` в `resetTask` — латентная ловушка: единственный вызывающий контекст передаёт,
  но сигнатура молча разрешает не удалять логи.

#### C7. 185 строк промптов — приватные функции companion object
`TransitionViewModel.kt:52-266`

`formatInvariants` (81-97), `systemPlanning` (99-149), `systemExecution` (151-184),
`systemValidation` (186-214), `systemDone` (216-222), `systemArbiter` (231-265).
Диспетчер `buildSystem` — на `:820`, бюджет токенов `maxTokensFor` — на `:55`, **760 строк врозь**.

Промпты — фактическая спецификация поведения пяти агентов и самое изменяемое в модуле — лежат
посреди класса, который ещё делает HTTP и Room. `private` в companion недоступен даже тесту
в том же пакете: задокументированное на `:227-228` свойство арбитра («видит только задачу, план
и инварианты») **невозможно утверждать снаружи класса**.

#### C8. Словарь тегов — контракт без владельца
`TransitionViewModel.kt:65-77` × промпты × `handleTags` × `stripTags`

Протокол определён дважды: как русская проза в промптах (`:123`, `:128`, `:134-141`, `:180-181`,
`:206`, `:212`, `:263-264`) и как 7 регекспов. Реакция — в `handleTags` (`:633-699`), извлечение —
в `parseAndSaveInvariants` (`:701-745`) и `parsePlan` (`:967-970`), `[VERDICT:]` — вообще
в четвёртом месте (`:575-577`), и каждый тег обязан быть перечислен в `stripTags` (`:972-982`).

Добавить или переименовать тег = 4 согласованных правки. Забыть `stripTags` — сырой тег утечёт
в пузырь пользователю. Забыть промпт — регексп станет мёртвым. Проверить «парсится ли
`[NEXT: EXECUTION reason=x]`» нельзя: всё приватное внутри Android-ViewModel.

#### C9. `TransitionUiState.kt` — три файла в одном
`TransitionUiState.kt:10-118`

Один presentation-файл объявляет `TaskState` (домен), `MessageType` (UI), `TaskData`
(персистентный агрегат — под заголовком `// ── Domain models ──` внутри presentation),
`ChatMessage`, три типа событий и собственно UI-состояние.

Отдельно: `callLogs` в UI-состоянии растёт по записи на вызов, каждая держит полный ~4 КБ
системный промпт и сырой ответ (`LlmCallLog.kt:13-14`), никогда не тримится и не персистится,
а нужна только для `LogExporter` по требованию и бейджей `invariantResults` (`:479-485`).
*(Заметка: `TransitionUiState` — data class, `copy` на каждый токен shallow, идентичность списка
не меняется — перерасхода на стриминге нет. Проблема именно в удержании, не в копировании.)*

#### C10. Дублирование с day-14
`api/TransitionApi.kt` vs `day14/api/InvariantApi.kt` — различий **три строки**: импорт DTO (`:4`),
имя класса (`:26`), вызов `setBody` (`:46`). `BASE_URL`, `ANTHROPIC_VERSION`,
`MODEL = "claude-haiku-4-5"` и весь SSE-цикл идентичны.
`grep -rln 'api.anthropic.com/v1/messages' feature/*/src/main/java` → **15 файлов**.
`domain/LlmCallLog.kt` отличается только комментариями и одной подписью в логе.
Диффом ViewModel: 367 добавлено / 191 удалено против 868 строк day-14 → ~65% перенесено.

Транспортный фикс (баг парсинга SSE, смена модели, таймаут, маппинг ошибок) нужно применять 15 раз.

---

### D. Данные и персистентность

#### D1. `loadFromDb` восстанавливает половину состояния
`TransitionViewModel.kt:274-290`

Восстанавливаются task, messages, profile, working, invariants. **Не восстанавливаются**
`callLogs`, `transitionEvents`, `rejectedTransitions`, `conflictBanners` — сущности для логов нет вообще.

Триггер шире, чем смерть процесса: ViewModel берётся через `koinViewModel()`
(`TransitionScreen.kt:78`), то есть привязан к `ViewModelStoreOwner` назначения —
**простой уход с экрана и возврат** очищает `callLogs`, пока task и messages поднимаются из Room.

Иконка экспорта гейтится этим списком (`TransitionScreen.kt:255-259`) и просто исчезает без
объяснения; `callIndex` (`:854`) начинает с 1 заново, давая дублирующиеся индексы в одном файле.
Для учебного модуля, весь смысл которого — смотреть промпты, это потеря главного артефакта.
Утверждение KDoc `db/Entities.kt:7` («Pause & Resume is complete») неточно.

#### D2. Смерть процесса посреди стрима заклинивает задачу
`TransitionViewModel.kt:876-903`, `:521-524`

Ответ ассистента пишется **только** при `cause == null && accumulated.isNotEmpty()`;
частичный текст выбрасывается. Авто-триггер пишется в БД **до** старта стрима (`:521`).
`loadFromDb` не имеет пути возобновления, UI не имеет кнопки retry.

Перезапуск во время EXECUTION шага 3/5 → задача показывает «Шаг 3/5», чат заканчивается на
последнем **видимом** сообщении пользователя (`AUTO_TRIGGER` отфильтрован, `TransitionScreen.kt:304`),
и продвинуть её нечем: `[STEP DONE]` придёт из ответа, которого не будет.

Тот же путь срабатывает на осознанном `stopGeneration()` — частичный ответ исчезает из чата целиком.

#### D3. `updateState` вне корутины записи + незащищённые fire-and-forget launch'и
`TransitionViewModel.kt:752-764`, `:657-669`

```kotlin
viewModelScope.launch { taskDao.updateProgress(...) }   // 752-763
updateState { it.copy(task = newTask) }                 // 764 — снаружи
```

Гонки здесь нет (`Main.immediate` стартует тело `launch` эагерно), но есть расхождение при отказе:
UI продвигается независимо от того, записалась ли строка. Правильный образец уже есть в этом же
файле — `removeInvariant` (`:430-433`) и `executeTransition` (`:393-404`).

Незащищённые `launch` без `try/catch`, любой из которых валит процесс: `:752`, `:657`, `:728`,
`:496`, `:922`, `:554-615` (арбитр, включая `messageDao.insert` на `:601`) и — главное — `:770`
(см. B2).

#### D4. `resetTask` не транзакционен
`TransitionViewModel.kt:920-933`

Пять последовательных `delete` + чистка файлов, `taskDao.delete` **последним**. Ни `@Transaction`,
ни `db.withTransaction` — сама база даже не инжектится (`TransitionModule.kt:35` отдаёт только DAO).
Внешних ключей и каскадов в `Entities.kt` нет.

Убить приложение между `messageDao.deleteByTask` и `taskDao.delete` → `loadLatest()` поднимет
задачу в EXECUTION «Шаг 3/5» с пустой перепиской и без инвариантов. Состояние **восстановимое**
(повторный сброс дочистит), поэтому severity — minor. Обратный сценарий (осиротевшие дочерние
строки при удалённом родителе) **невозможен**: родитель удаляется последним.

#### D5. Иммутабельность инвариантов держится только в БД — в памяти она сломана
`db/Daos.kt:74-75` × `TransitionViewModel.kt:739-742`

DAO вставляет с `OnConflictStrategy.IGNORE` (осознанное решение, коммит `09bfe4c`), но код
**безусловно** заменяет инвариант в памяти:

```kotlin
updateState { s -> val updated = s.invariants.filter { it.key != key } + invariant; s.copy(invariants = updated) }
```

Ассистент, переэмитивший `[INV: no_rxjava | Не использовать RxJava]` **без** `FORBIDDEN=`,
получает `hasCodeCheck == false` (`Invariant.kt:19-20`) → `InvariantChecker.validate` его отфильтрует
(`Invariant.kt:37-38`) → код-чек тихо отключён на всю сессию, пока `formatInvariants` продолжает
уверять модель, что ограничение постоянно. После перезапуска БД воскрешает исходное определение —
показанное и реально применяемое расходятся.

#### D6. Мелочи персистентности
- `InvariantDao.loadByTask` сортирует `ORDER BY addedInPhase ASC` (`Daos.kt:71`) — это **строковая**
  сортировка: `EXECUTION < PLANNING < VALIDATION`. Порядок не имеет смысла; хронологии нет
  (нет `createdAt` у инвариантов).
- `forbidden`/`required` хранятся строкой через запятую (`Entities.kt:63-64`) — ключевое слово
  с запятой непредставимо.
- `loadLatest()` берёт только свежую задачу; старые не удаляются никогда — БД неограниченно растёт.
- `fallbackToDestructiveMigration(true)` при `version = 2` (`TransitionModule.kt:21`,
  `TransitionDatabase.kt:14`) — любая правка схемы стирает всё молча.
- `TaskState.valueOf(state)` на `:1008` — единственная незащищённая конверсия при загрузке.

---

### E. Качество LLM-контура

#### E1. Арбитр — гейт, чья ценность в воспроизводимости — работает на дефолтной температуре
`api/dto/TransitionDto.kt:7-13`

В `TransitionRequest` нет ни `temperature`, ни `top_p`. `TransitionApi.kt:46` конструирует запрос
без sampling-параметров → всё, включая арбитра, уходит с дефолтом Messages API (1.0) — максимум
энтропии для бинарного решения по пяти субъективным критериям (`:248-260`).

`claude-haiku-4-5` (`TransitionApi.kt:34`) **принимает** `temperature` (параметр удалён только
на Opus 4.7+). Арбитр — единственный запрос, где низкая температура очевидно уместна, а чат
и планирование законно хотят дефолт: нужен **пер-вызовный** параметр, не глобальный.

#### E2. `InvariantChecker` — подстрочный поиск по прозе
`domain/Invariant.kt:40-47`

```kotlin
val lower = response.lowercase()
val forbiddenHit = inv.forbidden.firstOrNull { it.lowercase() in lower }
```

Ни границ слова, ни отрицаний, ни различия «использует» / «упоминает».

- **False positive:** `forbidden="Ktor"` срабатывает на «здесь я намеренно **не использую** Ktor»,
  на `KtorClientNotUsed`, на слово внутри URL. `forbidden="RxJava"` срабатывает на
  «вместо RxJava берём Flow» — на предложении, доказывающем соблюдение.
- **False negative:** `required.none { }` даёт семантику **ИЛИ** — `REQUIRED=ViewModel,LiveData,StateFlow`
  удовлетворяется единственным упоминанием любого из трёх. `required="Kotlin"` проходит на
  «Kotlin — плохой выбор, пишем на Java».
- `Invariant.check` (`:12-17`) — мёртвый дубликат той же логики (вызывается только
  `InvariantChecker.validate`, `:473`). Две копии разъедутся.
- Байпас VALIDATION/DONE (`:465-467`) — осознанный компромисс (коммит `1c71dd2`), но следствие
  нигде не записано: **в двух фазах, чья работа — сертифицировать результат, код-энфорсмент
  инвариантов равен нулю**, а EXECUTION, где он работает, тоже отвечает прозой (`:179-183`).

#### E3. Retry-промпт передаёт модели ровно ту подстроку, которую потом ищет матчер
`TransitionViewModel.kt:507-513` × `domain/Invariant.kt:43`

`buildRetryPrompt` подставляет `v.reason`, а `reason` = «Содержит запрещённое: «$forbiddenHit»» —
литеральный запрещённый токен — в сообщение с `role = "user"`. Retry уходит с `isRetry = true`
(`:499`), и второй проход безусловно идёт в `else` (`:501-504`) → `InvariantConflict(isFinal = true)`,
третьего шанса нет, при `maxTokensFor(EXECUTION) = 8192`.

Проверяется **ответ**, а не промпт, поэтому это не детерминированный, но высоковероятный
самонаведённый false final-conflict: естественное «Переписываю без Ktor…» снова триггерит матчер.
Пользователь видит красный баннер про нарушение ограничения, которое агент только что соблюл —
это хуже, чем отсутствие проверки: приучает игнорировать баннер.

#### E4. `stripTags` работает по частично накопленному стриму
`TransitionViewModel.kt:867-868`

Все паттерны в `stripTags` (`:972-982`) требуют закрывающей `]`. Полутег матчится ничем и
рендерится дословно, пока скобка не придёт. Пользователь смотрит, как по пузырю ползёт
`[INV: no_rxjava | Не использовать RxJava | FORBIDDEN=RxJav` — прямо вопреки обещанию в промпте
(`:144`: «Теги [INV: ...] — служебные, пользователь их не видит»). Длинный `[PLAN: …]` из 3-7 шагов —
самый заметный случай.
*(Обрыв/отмена не оставляют полутег на экране: `:902`, `:906` и `:917` чистят `streamingText`.)*

#### E5. Извлечение памяти: два неограниченных последовательных вызова на ход, JSON регекспом
`memory/InvariantExtractor.kt:30`, `:33`, `:53` × `TransitionViewModel.kt:775-777`

- Два `api.complete` **последовательно** (`await` один за другим) — три round-trip'а на ход вместо одного.
- Вход **не оконный**: `messages.filter { it.phase == ... }` без `takeLast`, в отличие от
  `buildContextMessages` (`:813`). В EXECUTION это транскрипт с 8192-токенными ответами, дважды.
- JSON парсится `Regex(""""([^"]+)"\s*:\s*"([^"]+)"""")` (`:53`), хотя `Json`-синглтон уже в графе
  (`TransitionModule.kt:31`). Регексп молча теряет не-строковые значения, ломается на экранированной
  кавычке и, сканируя всё между первой `{` и последней `}`, соберёт пары из примера, который модель
  напечатала, объясняя себя.
- Гард `task == null` стоит **до** suspend-вызовов (`:772`), а записи в DAO — **после** (`:785-786`):
  сброс во время полёта создаст строки для удалённой задачи (внешних ключей нет) и вернёт факты в UI.
- Факты только мержатся (`:789`) — карты растут монотонно и целиком уходят в системный промпт (`:105-108`).
- Эти два вызова идут мимо `streamResponse` → **отсутствуют в `callLogs`**: экспортированный лог
  недосчитывает по два реальных вызова API на каждый ход пользователя.
- `updateMemory` зовётся только из `sendChatMessage` (`:452`), не из `sendAutoTrigger` (`:530-533`) —
  рабочий контекст не обновляется во время авто-исполнения, то есть в фазе, генерирующей больше всего контекста.

---

### F. UI

#### F1. Вердикт арбитра восстанавливается по эмодзи из персистентного текста
`TransitionScreen.kt:689`

```kotlin
val isRejectedArbiter = msg.type == MessageType.ARBITER_VERDICT && msg.content.startsWith("❌")
```

Различие approved/rejected известно в точке создания (`TransitionViewModel.kt:581-586` / `:595-600`),
но `MessageType` имеет одну константу `ARBITER_VERDICT`. Эмодзи становится несущим дискриминатором,
записанным в колонку `tr_messages.content`. Правка формулировки или локализация молча превратит
отказ в обычный пузырь ассистента — без ошибки компиляции.

#### F2. LazyColumn: фильтр без `remember`, индекс в ключе, тройной автоскролл
`TransitionScreen.kt:88-104`, `:304-338`

- `state.messages.filter { ... }` + `forEachIndexed` внутри билдера — пересчёт на каждую
  рекомпозицию, включая каждый токен стрима. На чате из десятков элементов это чистота, а не перф.
- `key = "phase_${msg.phase}_$index"` — индекс в ключе. Латентно: сейчас из середины `messages`
  ничего не удаляется.
- Элементы streaming (`:313`), loading (`:322`), `ArbiterCheckingBanner` (`:330`) и
  `PlanReadyHint` (`:336`) — **без ключей**.
- Три `LaunchedEffect` читают `listState.layoutInfo.totalItemsCount` **до** укладки новых элементов —
  цель скролла может отставать на один элемент. Это единственный конкретный дефект здесь;
  «борьба за мьютекс» — не подтверждается: эффект на `streamingText` перезапускается каждым токеном
  и его неанимированный `scrollToItem` побеждает.

#### F3. `state.task!!` на `TransitionScreen.kt:280`
Внутри `if (state.task != null)`, но smart cast невозможен для внешнего property — двойной
восклицательный знак уходит вместе с переносом в локальную переменную.

#### F4. Мусор от копипаста
- `TransitionScreen.kt:3` — `import androidx.compose.animation.animateContentSize`, не используется.
- `TransitionScreen.kt:72` — `import com.berg.airapp.day15.presentation.MessageType`, импорт **своего же пакета**.
- `TransitionViewModel.kt:37` — `import java.util.UUID`, не используется.
- `TransitionScreen.kt:488-492` — заголовок секции без функции под ним (см. C1).
- `TransitionApi.complete` документирован как общий, но используется только `InvariantExtractor`.

---

## 4. План рефакторинга

Принцип: **сначала починить то, что ломает работу, потом двигать код**. Каждый этап
самостоятельно компилируется и запускается; после этапов 1-4 поведение не меняется.

### Этап 0 — Блокеры (без перестановки кода) ✅ ВЫПОЛНЕНО

Точечные правки в текущих файлах. Делать первым, чтобы дальше рефакторить рабочее приложение.

| # | Что | Где |
|---|---|---|
| 0.1 | Окно контекста по **ходам**, а не по сообщениям: срезать с начала до первого `role == "user"`, схлопывать подряд идущие одинаковые роли | `:803-816` |
| 0.2 | `try/catch/finally` вокруг `updateMemory`; `.catch {}` внутри `TransitionApi.complete`; ревизия остальных голых `launch` | `:769-795`, `TransitionApi.kt:70-76` |
| 0.3 | Разделить три исхода арбитра: `Ok` / `Rejected(reason)` / `Unavailable(cause)`. На `Unavailable` — **не** трогать `hasPlan`, показать retry-баннер, записать причину в `LlmCallLog` | `:548-629` |
| 0.4 | Проверять `hasPlan`/наличие плана **до** вызова арбитра; не писать «план принят» до применения перехода | `:677-679`, `:364-376` |
| 0.5 | Терминальное условие EXECUTION в коде: `step > total` → `VALIDATION`. Клампить `step`. Отказывать `EXECUTION→VALIDATION` при `step <= total` | `:640-650`, `:747-765` |
| 0.6 | `onDone` выбирает **одно** следующее действие (retry XOR advance); сообщение пишется только после старта стрима | `:450-454`, `:848` |
| 0.7 | Откат VALIDATION→EXECUTION: сохранять `done`, не сбрасывать на шаг 1, прокидывать `reason` в промпт и авто-триггер; счётчик откатов с жёстким стопом | `:381-389`, `:408`, `:151-184` |
| 0.8 | Вернуть `items(state.transitionEvents) { TransitionEventBanner(...) }` в LazyColumn | `TransitionScreen.kt:297` |
| 0.9 | Обезвредить примеры тегов в промптах (плейсхолдеры, которые не парсятся); якорить регекспы на начало/конец строки; игнорировать теги внутри ``` | `:123`, `:134-141`, `:206`, `:65-77` |
| 0.10 | Мерж инвариантов в памяти привести к семантике DAO: `if (none { it.key == key }) add else keep` | `:739-742` |
| 0.11 | Отменяемость арбитра: хранить `Job`, отменять в `stopGeneration()`, `isArbiterChecking` в `finally` | `:554`, `:914-918` |

### Этап 1 — Чистые извлечения (поведение неизменно, появляются тесты) ✅ ВЫПОЛНЕНО

Только `Cut → Paste → сделать public`. Ничего не переписывать.

**1.1 `domain/prompt/TransitionPrompts.kt`** — забирает `:55-61` и `:81-265`.
```kotlin
object TransitionPrompts {
    fun planning(profile: Map<String, String>, task: String, invariants: List<Invariant>): String
    fun execution(profile, task, step, total, current, plan, done, working, invariants, rework: String?): String
    fun validation(task, plan, done, invariants): String
    fun done(task, invariants): String
    fun arbiter(task: String, plan: List<String>, invariants: List<Invariant>): String   // ← без messages, навсегда
    fun maxTokensFor(state: TaskState): Int
}
```
Бюджет токенов переезжает к промптам — они меняются вместе. **−190 строк** из VM.
Первый тест: «промпт арбитра не содержит ни одного сообщения диалога» (сейчас недоказуемо, C7).

**1.2 `domain/TagParser.kt`** — забирает `:65-77`, `:701-726`, `:575-577`, `:967-982`.
```kotlin
object TagParser {
    fun parse(raw: String): ParsedTags
    fun strip(raw: String): String          // строится из того же списка регекспов
    fun stripPartial(raw: String): String   // отсекает хвост от последней незакрытой '['  → чинит E4
}
data class ParsedTags(
    val plan: List<String>, val planSubmitted: Boolean, val validationSubmitted: Boolean,
    val stepDone: Boolean, val next: NextTag?, val invariants: List<Invariant>, val verdict: Verdict?
)
```
Убивает четырёхкратную связность C8: новый тег нельзя добавить, не попав в `strip`.
Тесты: каждый тег, регистр, теги в code fence, полутег, `[PLAN: |]`.

**1.3 `data/Mappers.kt`** — забирает `:984-987` и `:993-1043`.

### Этап 2 — Domain перестаёт зависеть от presentation ✅ ВЫПОЛНЕНО

**2.1** Перенести из `presentation/TransitionUiState.kt` в `domain/`:
`TaskState` → `domain/TaskState.kt`; `TaskData`, `ChatMessage` → `domain/Task.kt`;
`TransitionEvent`, `RejectedTransitionEvent`, `InvariantConflict` → `domain/TransitionEvents.kt`.
В presentation остаются только `MessageType` и `TransitionUiState`. Снимает C3 и C9.

**2.2** Дать `LlmCallLog` свой `LoggedMessage(role, content)` вместо `api.dto.MessageDto`; маппинг на границе api.

**2.3** После переезда: `grep -rn '^import' domain/` не должен показывать ни `presentation`, ни `api`.

**2.4** Схлопнуть дубль `isRollback`: оставить `TransitionGuard.isRollback`, `TransitionEvent.isRollback`
сделать делегатом (сейчас живая копия — в presentation, доменная мертва, C4).

### Этап 3 — `TaskMachine`: одна чистая функция решения ✅ ВЫПОЛНЕНО

Ядро дня 15. Собирает пять разнесённых мест (C4) в одну тестируемую функцию.

```kotlin
sealed interface TransitionRequest {
    data class Advance(val to: TaskState, val reason: String) : TransitionRequest
    data object PlanSubmitted : TransitionRequest
    data object ValidationSubmitted : TransitionRequest
    data object StepDone : TransitionRequest
    data class ArbiterVerdict(val approved: Boolean, val reason: String) : TransitionRequest
}

sealed interface TransitionDecision {
    data class Rejected(val event: RejectedTransitionEvent) : TransitionDecision
    data class NeedsArbiter(val plan: List<String>) : TransitionDecision
    data class Apply(val task: TaskData, val event: TransitionEvent?, val trigger: String?) : TransitionDecision
}

object TaskMachine { fun decide(task: TaskData, request: TransitionRequest): TransitionDecision }
```

Внутрь заезжают: `TRANSITIONS`, предусловие `hasPlan`, сброс полей при входе в EXECUTION,
арифметика `advanceStep`, терминальное условие `step > total`, счётчик откатов.
`TransitionGuard.validate` остаётся приватной деталью `TaskMachine`.

Тогда правила B3, B7, B8 и C4 становятся **строчками одной функции**, а не эмерджентным
поведением пяти мест. Плюс `startTask` начинает проходить через `decide(IDLE, Advance(PLANNING))` —
строка `IDLE to listOf(PLANNING)` перестаёт быть декоративной.

Тестовый набор, который день 15 обязан иметь и не имеет:
`PLANNING→DONE` отклонён · `PLANNING→EXECUTION` без плана отклонён · после отказа арбитра план
остаётся и повторная подача возможна · `StepDone` на последнем шаге даёт `Apply(VALIDATION)` ·
откат сохраняет `done` · N откатов подряд дают `Rejected`.

### Этап 4 — `TaskRepository` и границы платформы ✅ ВЫПОЛНЕНО

**4.1 `data/TaskRepository.kt`** — забирает 5 DAO, мапперы, JSON-кодек, четыре копии 8-аргументного
`updateProgress` (C5):
```kotlin
suspend fun loadLatest(): TaskSnapshot?     // task + messages + profile + working + invariants
suspend fun createTask(task: TaskData)
suspend fun saveTask(task: TaskData)        // ← единственная реализация записи
suspend fun appendMessage(taskId: String, msg: ChatMessage)
suspend fun upsertInvariant(taskId: String, inv: Invariant, phase: String): Boolean  // false = IGNORE
suspend fun deleteInvariant(taskId: String, key: String)
suspend fun upsertFacts(taskId: String, profile: Map<String,String>, working: Map<String,String>)
suspend fun clear(taskId: String)           // @Transaction / db.withTransaction  → D4
```
Возврат `Boolean` из `upsertInvariant` (rowId == -1L при IGNORE) делает D5 структурно невозможным.

**4.2 `domain/LogSharer.kt` + `platform/AndroidLogSharer.kt`** (C6):
```kotlin
interface LogSharer { suspend fun share(logs: List<LlmCallLog>); suspend fun clearExports() }
single<LogSharer> { AndroidLogSharer(androidContext()) }   // application context
```
`shareLog()` и `resetTask()` теряют параметры, экран зовёт `viewModel.shareLog()`.
Добавить модулю свой `src/main/AndroidManifest.xml` с собственным `FileProvider` — иначе
модуль скрыто зависит от манифеста `:app`, помеченного как «Day 14».

**4.3** Конструктор VM: **7 → 4** (`LlmClient`, `InvariantExtractor`, `TaskRepository`, `LogSharer`);
`TransitionModule.kt:35` — с семи `get()` до четырёх.

### Этап 5 — `AgentOrchestrator`, ViewModel худеет ✅ ВЫПОЛНЕНО

Забирает `sendChatMessage` / `sendAutoTrigger` / `handleTags` / `enforceInvariants` /
`streamResponse` / `callArbiterAndTransition`.

Ключевое: **один владелец LLM-хода**. Не `private var streamingJob`, мутируемый из трёх мест
(корень B6 и C4), а single-flight очередь/актор — «ход в полёте» становится состоянием, а не
nullable-джобой, которую любой может отменить. `cancel()` накрывает стрим + арбитра + извлечение
памяти одним `Job`.

`callLogs` уезжает в `CallLogRecorder` (C9); в UI-состоянии остаётся `callCount: Int` — экрану нужен
только счётчик для кнопки экспорта.

ViewModel остаётся: `uiState`, `onInputChanged`, `sendMessage`, `stopGeneration`, dismiss-хендлеры,
тонкая складка результата оркестратора в состояние. **Цель: < 250 строк** (сейчас 1044).

### Этап 6 — UI ✅ ВЫПОЛНЕНО

F1 (`ARBITER_APPROVED` / `ARBITER_REJECTED` вместо снифинга эмодзи — старые строки деградируют
безопасно через `runCatching` на `:1035`), F2 (`items(list, key = { it.id })`, дивайдер внутри
элемента, ключи для streaming/loading, один эффект автоскролла через
`snapshotFlow { listState.layoutInfo.totalItemsCount }`), F3, F4.

### Этап 7 — ✅ 7a ВЫПОЛНЕН · ❌ 7b ОТКЛОНЁН

Этап разделился на две независимые части.

**7a — швы для тестируемости. Сделано.** Интерфейсы `LlmClient` и `TaskRepository` внутри дня,
без переезда куда-либо. Именно они открыли тесты `AgentOrchestrator`. Журнал — §14.

**7b — переезд транспорта и логирования в `:core`. Отклонено.** Обоснование — §15.
Что предполагалось поднять: `LlmClient` + Ktor SSE + `StreamChunk` + `MessageDto` (~113 строк),
`LlmCallLog` + `LogExporter` + `LogSharer` + Android-реализация (~162 строки).

**Что не поднимать в любом случае:** промпты, словарь тегов, машину состояний, арбитра,
`Invariant`. **Это и есть содержание урока** — каждый день обязан читаться и расходиться
самостоятельно.

### Этап 8 — Протокол управления · 8-A ✅ ВЫПОЛНЕН · 8-B ✅ ВЫПОЛНЕН

Корень B4, E4 и половины C8 — управляющие сигналы едут **в прозе**, и код сканирует их регекспами.
Этап убирает причину: сигнал перестаёт быть текстом.

Разделился на две части по типу вызова.

| | Что | Статус |
|---|---|---|
| **8-A** | арбитр → JSON-схема (`output_config.format`) | ✅ выполнено, журнал §16 |
| **8-B** | PLANNING / EXECUTION / VALIDATION → tool use | ✅ выполнено, журнал §17 |

Разделение не произвольное: у арбитра **нет прозы** — весь его вывод есть решение, поэтому схема
на весь ответ подходит идеально. У остальных фаз проза есть, она стримится в чат, и убирать её
в JSON нельзя, не сломав эффект печати. Им нужен tool use, где текст остаётся текстом, а
управление приходит отдельным типизированным блоком.

Сюда же относился **E1** (`temperature` арбитра — сделано, §16) и **B1** (бюджет окна в токенах —
отложено, §18).

---

## 5. Структура модуля

Планировалась как целевая; ниже — **фактическая, после этапов 0–8**. Отличия от исходного
плана помечены.

```
day15/                                              main: 4279 строк · test: 1659
├── domain/                        ← ничего не импортирует из других слоёв (LayeringTest)
│   ├── TaskState.kt          13
│   ├── Task.kt               86   TaskData, ChatMessage, MessageType*
│   ├── TransitionEvents.kt   55
│   ├── TaskMachine.kt       244   ЕДИНСТВЕННАЯ машина состояний
│   ├── TransitionGuard.kt    75   таблица топологии, используется TaskMachine*
│   ├── AgentTools.kt        264   каталог инструментов по фазам + decode*
│   ├── ArbiterVerdict.kt     68   схема вердикта + decode
│   ├── Invariant.kt          81   + ParsedInvariant (переехал из TagParser)
│   ├── LlmCallLog.kt        122   + offeredTools / toolCalls
│   ├── LogSharer.kt          14
│   └── prompt/TransitionPrompts.kt  229   без TAG_RULES и примеров тегов
├── agent/                         ← не трогает Room и Android (LayeringTest)
│   ├── AgentOrchestrator.kt 814   агентный цикл, очередь ходов
│   └── CallLogRecorder.kt    32
├── data/
│   ├── TaskRepository.kt     60   интерфейс
│   ├── RoomTaskRepository.kt 82   + @Transaction clear
│   └── Mappers.kt            83
├── api/
│   ├── LlmClient.kt          51   шов для тестов
│   ├── TransitionApi.kt     161   SSE: text_delta + сборка tool_use по индексу блока
│   └── dto/TransitionDto.kt 137   + tools / ToolDto / ContentBlockDto
├── db/                            миграции 1→2 и 2→3
├── memory/InvariantExtractor.kt   58
├── platform/                      AndroidLogSharer + Day15FileProvider + свой манифест
├── presentation/
│   ├── TransitionStore.kt    23   состояние, общее для VM и оркестратора*
│   ├── TransitionUiState.kt  56
│   ├── TransitionViewModel.kt 159
│   ├── TransitionScreen.kt  384
│   ├── TransitionBanners.kt 252   *
│   ├── TaskStatePanel.kt    202   *
│   └── TransitionChat.kt    154   *
├── di/TransitionModule.kt         4 get() у ViewModel вместо 7
└── src/test/                      97 тестов
    ├── agent/       AgentOrchestratorTest (21) + Fakes
    ├── api/         TransitionApiStreamTest (5), TransitionRequestTest (3)
    ├── architecture/ LayeringTest (5), MessageRenderingTest (3)
    └── domain/      TaskMachineTest (26), AgentToolsTest (12),
                     TransitionPromptsTest (10), TransitionGuardTest (7),
                     ArbiterProtocolTest (5)
```

**Отличия от исходного плана (`*`):**

- `MessageType` уехал в `domain`, а не остался в UI: он персистится колонкой и решает, попадёт ли
  сообщение в контекст модели — оставить его в `presentation` значило бы domain → presentation
  ради одного поля.
- `TransitionGuard` **не поглощён** `TaskMachine`, а остался таблицей топологии, которой машина
  пользуется: таблица читается за десять секунд и тестируется отдельно.
- Отдельного `domain/Arbiter.kt` нет — арбитр остался в оркестраторе. Его изоляция обеспечена
  подписью `TransitionPrompts.arbiter(task, plan, invariants)`, у которой нет параметра для
  диалога; выносить ради этого класс было нечего.
- `TransitionStore` — не было в плане. Появился в этапе 5: состояние нужно и ViewModel,
  и оркестратору, а `BaseViewModel` держит его приватно.
- Экран разбит на четыре файла вместо одного.
- `LlmCallLog` и `api/` **остались в модуле** — перенос в `:core` отклонён, см. §15.
- `TagParser` **исчез** в этапе 8-B: управляющий сигнал больше не текст. `ParsedInvariant`
  и `toKeywordList` переехали в `Invariant.kt` — они про формат хранения, а не про разбор.
- `AgentTools` не было в плане как отдельного файла: каталог инструментов по фазам — это и есть
  то, что заменило словарь тегов, и он обязан лежать в `domain` рядом с машиной состояний.

## 6. Порядок и оценка

| Этап | Риск | Даёт |
|---|---|---|
| 0 — блокеры | средний (правки логики) | приложение перестаёт падать и заклинивать |
| 1 — чистые извлечения | **нулевой** (cut/paste) | −350 строк из VM, первые тесты |
| 2 — domain ← presentation | низкий (переносы) | слои перестают врать |
| 3 — TaskMachine | средний | тема дня становится проверяемой |
| 4 — Repository + LogSharer | низкий | 7→4 в конструкторе, VM тестируема на JVM |
| 5 — Orchestrator | высокий (конкурентность) | один владелец LLM-хода, VM < 250 строк |
| 6 — UI | низкий | |
| 7a — швы (`LlmClient`, `TaskRepository`) | нулевой | оркестратор становится тестируемым |
| ~~7b — :core~~ | — | **отклонён**, см. §15 |
| 8-A — арбитр через JSON-схему | низкий | вердикт нельзя «не распарсить», §16 |
| 8-B — фазы через tool use | средний | неверный переход стал невыразимым, §17 |

Этап 1 можно делать **до** этапа 0: он безрисковый и сразу даёт место, где тесты для фиксов
этапа 0 вообще могут существовать. Рекомендуемый порядок — **1 → 0 → 3 → 2 → 4 → 5 → 6 → 7a**.

*Фактически выполнено в порядке 0 → 1 → 2 → 3 → 4 → 5 → 6 → 7a → 8-A.*

### Что осталось

| Что | Где описано | Почему не сделано |
|---|---|---|
| **B1** — бюджет контекстного окна в токенах | §18 | оптимизация, а не дефект — единственное, что осталось |
| 7b — вынос инфраструктуры в `:core` | §15 | отклонено осознанно |

Всё остальное из разделов 2–3 закрыто. Непокрытыми тестами остаются Compose (нужен
инструментальный прогон) и транзакционность `clear()` (нужна in-memory Room).

---

## 7. Журнал: этап 0

Выполнен целиком, в трёх проходах: правки → независимая проверка диффа → правки регрессий →
повторная проверка → правки. Не закоммичено.

### Что закрыто

**Блокеры**

| # | Было | Стало |
|---|---|---|
| B1 | `takeLast(10)` мог отдать контекст с `assistant` первым или два `user` подряд → 400 | `asValidConversation()`: срез с первого `user`, подряд идущие одинаковые роли **склеиваются** (не теряются). Окно применено и к `valMsgs`. Пустой результат → фолбэк на текст задачи |
| B2 | Сетевая ошибка в `updateMemory` роняла процесс | `agentScope` + `guarded()` вокруг всех агентных корутин; `updateMemory` c `try/catch/finally` и `isExtracting` в `finally` |
| B3 | Отказ арбитра чистил `hasPlan` → «план принят» + «план не сформирован» навсегда | `hasPlan` при отказе не трогается. Проверка `hasPlan` **до** вызова арбитра. «Принят» пишется только из применённого перехода (`executeTransition: Boolean` + `onApplied`) |
| B4 | Примеры тегов в промптах парсились как настоящие | Примеры в ``` -блоках + `TAG_RULES`; `stripCodeFences` (line-anchored) перед разбором. Тег внутри блока → видимый баннер, а не тишина |
| B5 | Сбой транспорта арбитра = отказ по существу | Три исхода: `Approved` / `Rejected(reason)` / `Unavailable(cause)`. `Unavailable` → баннер с «Повторить», план цел, причина в `LlmCallLog.error` и в экспорте |
| B6 | Один ответ мог запустить два стрима, второй убивал первый | `onResponseComplete` выбирает **одно** действие (retry XOR разбор тегов); захват данных ([INV:], [PLAN:]) вынесен из-под этого выбора |
| B7 | Нет терминального условия EXECUTION → «Шаг 6/5» и тупик | `step` кламплится, завершение — `allStepsDone`, переход в VALIDATION делает код. Гард 3 отклоняет преждевременный `[NEXT: VALIDATION]` |
| B8 | Цикл доработки бесконечен, `reason` терялся | `reworkNote` едет в промпт исполнителя, `done` сохраняется, `reworkCount` с лимитом `MAX_REWORKS = 2`, выход из доработки — в коде |

**Из разделов C/D/E/F**: возвращён рендер `transitionEvents` (был мёртвый код); `stopGeneration`
и `resetTask` теперь останавливают **весь** конвейер, а не только стрим; `persistTask` — единственная
точка записи задачи; иммутабельность инвариантов приведена к семантике DAO; сырой `[NEXT: EXECUTION]`
больше не обходит арбитра; неизвестное состояние в теге даёт баннер, а не тишину; `LlmCallLog.error`
+ вывод в экспорт; миграции `1→2` и `2→3` вместо стирания БД; файловый I/O ушёл с главного потока.

### Регрессии, которые внесли и убрали сами правки

Стоит зафиксировать — они показывают, где этот код особенно скользкий:

- Освобождение слота стрима перед `onDone` сделало **весь** межходовой конвейер неотменяемым:
  `Сброс` не останавливал авто-триггер, и тот дописывал строки в уже очищенные таблицы.
  → заменено на `agentScope` + `cancelChildren()`; отменяют только `sendMessage` / `stopGeneration`
  / `resetTask`, то есть всегда снаружи агентных корутин.
- Очистка `streamingText`/`isLoading` в `finally` разорвала атомарность с добавлением сообщения:
  ответ на кадр пропадал, поле ввода открывалось посреди хода. → один `updateState`, плюс
  `isSettling` на окно принятия решения о следующем ходе.
- Fall-through для co-emitted `[NEXT: X]` (чтобы тег не терялся) останавливал прогон, если переход
  отклонялся гардом. → результат `executeTransition` теперь читается, при отказе прогон продолжается.
- Безусловный выход из доработки срабатывал и на ход пользователя. → перенесён **после** разбора
  тегов, так что `[NEXT: PLANNING]` во время доработки снова достижим.
- Маршрутизация авто-триггеров через общий `onResponseComplete` включила извлечение памяти на
  каждом шаге плана (+2 LLM-вызова на шаг). → только пользовательские ходы, и по фазе запроса,
  а не по состоянию после перехода.

### Что осталось (сознательно вне этапа 0)

- **Тестов нет и написать их некуда** — всё изменённое приватно внутри Android-ViewModel.
  Это главный аргумент делать этап 1 следующим: `TagParser` и `TransitionPrompts` — единственное
  место, где поведение этапа 0 станет проверяемым.
- `temperature` для арбитра (E1) — этап 8, требует поля в DTO.
- `InvariantChecker` остаётся подстрочным матчером (E2), retry-промпт всё ещё передаёт модели
  запрещённый токен (E3) — этапы 6/8.
- `callLogs` по-прежнему теряются при уходе с экрана (D1); мёртвый дубль `Invariant.check`,
  сортировка инвариантов по `addedInPhase`, запятая в ключевых словах — этапы 4/6.
- `planRejected` не колонка, а выводится при загрузке из последнего вердикта арбитра —
  осознанный компромисс, чтобы не плодить схему на этапе 0.

### Проверка

`:app:assembleDebug` — успешно, без предупреждений Kotlin. Приложение на устройстве **не
запускалось**: нужен API-ключ и эмулятор. Логика верифицирована чтением и тремя независимыми
адверсариальными проходами; регексп `CODE_FENCE` проверен на контрпримере рецензента отдельно.

---

## 8. Журнал: этап 1

Только перенос кода, без изменения поведения — кроме одного пункта, отмеченного ниже.
Не закоммичено.

### Что извлечено

| Новый файл | Строк | Что забрал |
|---|---:|---|
| `domain/TagParser.kt` | 216 | 7 регекспов + `CODE_FENCE`, разбор всех тегов, `strip`, `stripPartial`, вердикт арбитра |
| `domain/prompt/TransitionPrompts.kt` | 270 | 5 системных промптов, `TAG_RULES`, `formatInvariants`, `maxTokensFor`, `ARBITER_MAX_TOKENS` |
| `data/Mappers.kt` | 86 | `encodeList`/`decodeList` и все 5 entity ↔ domain мапперов |

`TransitionViewModel.kt`: **1555 → 1148 строк** (−407).

Ключевое, что дало извлечение, помимо размера:

- **`strip` строится из того же списка, что читает `parse`.** Раньше каждый тег надо было
  вручную перечислить и в парсере, и в `stripTags`; забыть второе — утечка сырого тега в чат.
  Теперь такая ошибка невозможна структурно (§3, C8).
- **`TagParser` не зависит от `presentation`**: `[NEXT: X]` возвращает `target` строкой, тип
  состояния резолвит вызывающий. Один из двух доменных файлов, уже не нарушающих слои.
- **Подпись `TransitionPrompts.arbiter(task, plan, invariants)` — и есть гарантия изоляции.**
  Параметра для диалога нет; тест на это перестанет **компилироваться**, если кто-то его добавит.

### Единственное изменение поведения

`TagParser.stripPartial` для стриминга: хвост от незакрытой скобки придерживается, пока скобка не
закроется — но только если он похож на начало известного тега, так что обычная `[` в прозе
рендерится сразу. Это чинит E4 (полутег ползёт по пузырю). В плане этот пункт стоял именно
в 1.2, поэтому сделан здесь, а не в этапе 0.

### Тесты — то, ради чего этап и делался

Появился `src/test`, **38 тестов, все зелёные**:

| Файл | Тестов | Что сторожит |
|---|---:|---|
| `TagParserTest` | 22 | эхо примеров из промпта инертно; сбитая пара ``` не съедает настоящий тег; тег внутри блока кода **сообщается**, а не теряется; непарсящийся вердикт — `null`, а не отказ; `stripPartial` |
| `TransitionPromptsTest` | 9 | арбитр не может получить диалог; инварианты доезжают во все три фазы; промпт доработки не содержит пустого «Текущий шаг N/N»; forward-промпт не просит `[NEXT: VALIDATION]` |
| `TransitionGuardTest` | 7 | топология, откаты, терминальность DONE, текст отказа |

Тесты проверены на неложность мутацией: возврат `CODE_FENCE` к наивной версии `` ```[\s\S]*?``` ``
роняет ровно тот тест, который эту регрессию сторожит (`an inline backtick run does not shift
fence pairing and eat a real tag`), и только его.

### Долг, оставленный сознательно

`TransitionPrompts` и `data/Mappers.kt` всё ещё импортируют `TaskState`/`TaskData` из
`presentation` — ровно как `TransitionGuard` до них. Это не расширение проблемы, а её
перенос в одно место: этап 2 переносит модели задачи в `domain` и закрывает все три импорта
одним движением.

---

## 9. Журнал: этап 2

Только переносы типов и разворот зависимостей. Поведение не менялось. Не закоммичено.

### Что переехало

| Из | В | Что |
|---|---|---|
| `presentation/TransitionUiState.kt` | `domain/TaskState.kt` | `TaskState` |
| " | `domain/Task.kt` | `TaskData`, `ChatMessage`, `MessageType` |
| " | `domain/TransitionEvents.kt` | `TransitionEvent`, `RejectedTransitionEvent`, `InvariantConflict`, `ArbiterUnavailable` |

`presentation/TransitionUiState.kt`: **172 → 56 строк**, остался только `TransitionUiState`.
`LlmCallLog` получил собственный `LoggedMessage(role, content)` вместо `api.dto.MessageDto` —
маппинг делает ViewModel на границе транспорта.

`MessageType` переехал вместе с `ChatMessage`, а не остался в UI, как предполагал план: он не
только про отрисовку — он персистится колонкой `type` и определяет, попадёт ли сообщение в
контекст модели (`AUTO_TRIGGER` уходит в LLM, но скрыт от пользователя). Оставить его в
`presentation` означало бы domain → presentation ради одного поля.

### Что это дало

`grep -rn '^import com.berg.airapp.day15.(presentation|api|db|data|memory|di)' domain/` → пусто.
Домен больше не тянет за собой ни экран, ни сеть; KDoc `TransitionGuard` («топология живёт
здесь, в domain-слое») наконец не опровергается импортом прямо над собой.

Схлопнут дубль `isRollback`: правило отката было определено дважды — живая копия в
`presentation`, мёртвая в `domain`. Теперь одно определение в `TransitionGuard`, а
`TransitionEvent.isRollback` делегирует.

### Тесты

`LayeringTest` — 3 теста, которые сторожат саму границу: domain не импортирует другие слои
модуля, domain не импортирует Android, `data` не тянет `api`/`presentation`.

Всего **41 тест, все зелёные**. Проверено мутацией: добавление
`import ...presentation.TransitionUiState` в `domain/TaskState.kt` роняет ровно
`domain depends on nothing else in this module`.

Это важнее остальных тестов: разворот зависимостей — единственная правка, которая иначе
молча откатывается первой же строчкой `import` в чужой ветке.

### Остаток

`TaskData`/`TaskState` живут в domain, но машина состояний всё ещё размазана — гарды 2-4,
сброс полей и арифметика шагов остались в ViewModel. Это ровно предмет **этапа 3** (`TaskMachine`),
и теперь для него есть куда переезжать.

---

## 10. Журнал: этап 3

Машина состояний собрана в `domain/TaskMachine.kt` (244 строки). Не закоммичено.

### Что переехало из ViewModel

Все правила, которые раньше требовали прочитать пять мест:

| Было где | Стало |
|---|---|
| `TransitionGuard.validate` | гард 1 внутри `advance()` |
| проверка `hasPlan` в `executeTransition` | гард 2 |
| `allStepsDone` в `executeTransition` | гард 3 (с исключением для доработки) |
| лимит `MAX_REWORKS` | гард 4 |
| блок сброса полей `when { ... }` | `TaskData.transitioned(to, reason)` |
| `advanceStep` (арифметика шагов, без гардов) | `TaskData.withStepAdvanced()` |
| маршрутизация арбитра в `handleTags` | `TransitionRequest.PlanSubmitted` → `NeedsArbiter` |
| тексты авто-триггеров в `executeTransition` | `triggerFor(task)` |

`TransitionViewModel.kt`: **1160 → 1011 строк**. `executeTransition`, `capturePlan` и
`advanceStep` удалены целиком; вместо них `dispatch(request)` + `apply(decision)` — ViewModel
больше не знает ни одного правила перехода, он превращает решение в состояние, запись, баннер
и следующий ход.

### Что это дало сверх размера

**Обход арбитра стал невозможен структурно.** Раньше сырой `[NEXT: EXECUTION]` доходил до
PLANNING→EXECUTION через гарды 1-2, минуя гейт, ради которого существует день 15; запрет был
приписан отдельной проверкой в `handleTags`. Теперь `Advance(EXECUTION)` из PLANNING —
отказ по определению, а выполнить этот переход может только `ArbiterVerdict(approved = true)`.
Это не проверка, а разные входы в машину.

**Шаг плана и переход стали одним решением.** `[STEP DONE]` на последнем шаге раньше делал
две записи (продвинуть шаг, затем перейти); теперь `decide` возвращает один `Apply` с уже
итоговой задачей — атомарно, одна запись в БД.

### Тесты

`TaskMachineTest` — **26 тестов**. Каждый случай раньше был достижим только через живой диалог
с моделью, потому что правила были размазаны по четырём методам ViewModel.

Всего **67 тестов, все зелёные**.

Проверено мутациями — три правки в `TaskMachine`, каждая роняет свой тест и только его:

| Мутация | Падает |
|---|---|
| откат в PLANNING оставляет `hasPlan = true` | `rolling back to planning invalidates the plan…` + `after a rollback…` |
| разрешить сырой `[NEXT: EXECUTION]` из PLANNING | `a raw NEXT EXECUTION from planning is refused…` |
| снять исключение доработки из гарда 3 | `a rework returns even from a task whose done list is short` |

Третью мутацию первый набор тестов **не поймал** — тест на возврат из доработки использовал
задачу с полным `done`, где гард проходит и без исключения. Дописан тест на тот единственный
случай, ради которого исключение и добавлено: задача, восстановленная из схемы, где гарда 3
ещё не было, и потому стоящая в VALIDATION с неполным `done`. Теперь ловится.

### Остаток

`TransitionGuard` остался отдельным объектом — `TaskMachine` использует его как таблицу
топологии. Разумно: таблица читается за десять секунд и тестируется отдельно.

Следующее по плану — **этап 4** (`TaskRepository` + `LogSharer`): 5 DAO и `Context` уходят
из ViewModel, конструктор с 7 параметров до 4.

---

## 11. Журнал: этап 4

Персистентность и Android ушли из ViewModel. Не закоммичено.

### Что появилось

| Файл | Строк | Роль |
|---|---:|---|
| `data/TaskRepository.kt` | 114 | единственное, что знает, как задача хранится |
| `domain/LogSharer.kt` | 14 | интерфейс шаринга логов |
| `platform/AndroidLogSharer.kt` | 46 | реализация: файл, FileProvider, share sheet |
| `platform/Day15FileProvider.kt` | 12 | собственный provider модуля |
| `src/main/AndroidManifest.xml` + `res/xml/day15_file_provider_paths.xml` | — | модуль перестал зависеть от манифеста `:app` |

Конструктор ViewModel: **7 параметров → 4** (`api`, `extractor`, `repository`, `logSharer`);
в Koin — четыре `get()` вместо семи. `TransitionViewModel.kt`: **1011 → 938 строк**.

### Что это дало

- **Одна реализация записи задачи.** `saveTask` вместо четырёх копий 8-аргументного
  `updateProgress`. Новое персистентное поле — одна правка, а не четыре расходящихся.
- **Иммутабельность инвариантов стала структурной.** `insertIfAbsent` возвращает rowId
  (`-1` при конфликте), и память обновляется **только если строка реально записалась**.
  Раньше код обновлял память безусловно, а БД молча игнорировала — показанное и применяемое
  расходились до ближайшего перезапуска.
- **`resetTask` стал атомарным** — `db.withTransaction` вместо пяти последовательных удалений.
- **Модуль перестал скрыто зависеть от `:app`.** Он объявляет свой provider под своей
  authority. Merger склеивает `<provider>` по имени класса, поэтому понадобился подкласс
  `Day15FileProvider` — с `androidx.core.content.FileProvider` сборка падала на конфликте.
- **`Context` больше не параметр метода ViewModel.** `shareLog()` и `resetTask()` без
  аргументов; `AndroidLogSharer` берёт **application**-контекст, а не Activity.

### Тесты

`LayeringTest` пополнился четвёртым: presentation не импортирует `db`, `android.content`,
`android.net`, `FileProvider` и `java.io.File`. Проверено мутацией — возврат импорта
`db.TaskDao` в ViewModel роняет именно его.

Всего **68 тестов, все зелёные**.

### Честный пробел

Транзакционность `clear()` **тестом не покрыта**: мутация `db.withTransaction { }` →
обычного блока проходит все тесты. Для проверки нужна in-memory Room + Robolectric —
отдельная инфраструктура, которой в модуле нет. Отмечаю явно, чтобы это не выглядело
покрытым.

### Остаток

`TransitionViewModel` — 938 строк: в нём остались оркестрация (`streamResponse`,
`sendAutoTrigger`, `onResponseComplete`, арбитр) и `callLogs` в UI-состоянии.
Это предмет **этапа 5**.

---

## 12. Журнал: этап 5

Агентный цикл вынесен из ViewModel. Не закоммичено.

### Что появилось

| Файл | Строк | Роль |
|---|---:|---|
| `agent/AgentOrchestrator.kt` | 757 | всё, что говорит с моделью и реагирует на сказанное |
| `agent/CallLogRecorder.kt` | 36 | транскрипты вызовов |
| `presentation/TransitionStore.kt` | 24 | единственная изменяемая копия состояния экрана |

`TransitionViewModel.kt`: **938 → 158 строк** (цель по плану была < 250). В нём остались
`uiState`, пользовательские намерения, dismiss-хендлеры и восстановление из БД.

### Главное: один ход за раз — структурно

Ходы идут через `Channel` с **единственным потребителем**. Следующий ход
(шаг плана, повтор после нарушения инварианта, авто-триггер после арбитра) **ставится в очередь**
из завершения предыдущего и стартует только когда тот закончился.

Раньше «ровно один следующий ход» держалось на дисциплине `onResponseComplete` — правиле,
которое надо помнить. Теперь два одновременных стрима — то, что код не умеет выразить.

Побочно закрылось: `retryArbiter` больше не может стартовать параллельно живому ходу (находка
второго раунда проверки этапа 0) — он просто встаёт в очередь.

`stop()` сливает очередь, отменяет текущий ход и извлечение памяти. Потребитель при этом жив:
отменяется дочерняя корутина хода, а не цикл.

### Прочее

- `callLogs` уехали из UI-состояния в `CallLogRecorder`; в состоянии остался `callCount: Int` —
  экрану нужен только он (для кнопки экспорта).
- `TransitionStore` заменил `BaseViewModel` **только в этом модуле**: базовый класс существует,
  чтобы дать ViewModel state flow, а здесь состояние нужно ещё и оркестратору. Остальные дни
  `BaseViewModel` не трогают.
- Store, recorder и оркестратор создаются **внутри** ViewModel, а не инжектятся: их время жизни
  буквально равно её времени жизни, и оркестратор крутится в `viewModelScope` — ровно тот же
  жизненный цикл, что был у `agentScope` до выделения.

### Тесты

`LayeringTest` — пятый тест: пакет `agent` не импортирует Room и Android. Проверено мутацией.

Всего **69 тестов, все зелёные**.

### Честный пробел — и он крупный

**Сам `AgentOrchestrator` юнит-тестами не покрыт.** Заявление «один ход за раз» проверено
только чтением кода, не тестом. Чтобы его проверить, нужны подделки для `TransitionApi`,
`TaskRepository` и `InvariantExtractor` — все три сейчас финальные классы без интерфейсов.
Извлечение `LlmClient` (этап 7) даёт первый шов; остальные — работа сверх плана.
*(Уточнено в §14: швов оказалось два, а не три — `InvariantExtractor` подменяется тем же фейком.)*

Пока это не сделано, этап 5 опирается на то же, на что опирался этап 0: внимательное чтение.
Приложение на устройстве не запускалось — нужен API-ключ и эмулятор.

### Остаток

`TransitionScreen.kt` — 895 строк, самый большой файл модуля. Это **этап 6**.

---

## 13. Журнал: этап 6

UI. Не закоммичено.

### F1 — вердикт арбитра больше не определяется по эмодзи

`MessageType.ARBITER_VERDICT` разделён на `ARBITER_APPROVED` и `ARBITER_REJECTED`.
Раньше отличить одно от другого можно было только по тому, начинается ли текст с «❌» —
эмодзи, записанный в колонку `tr_messages.content` и читаемый обратно как дискриминатор.
Правка формулировки или локализация молча превращали отказ в обычный пузырь ассистента,
без ошибки компиляции.

Старая константа **оставлена** и читается: убрать её значило бы, что строки, записанные
раньше, декодируются в `CHAT` и рисуются как сообщение самого пользователя. Новыми
сообщениями она не пишется никогда.

Тот же снифинг был во втором месте — в выводе `planRejected` при восстановлении из БД.
Теперь и там сравнение по типу.

### F2 — список

- `itemsIndexed(visibleMessages, key = { _, msg -> msg.id })` вместо `forEachIndexed` с
  `item(key = "phase_..._$index")`: индекс в ключе инвалидирует все строки после любого удаления.
  Разделитель фазы рисуется **внутри** строки, которую он открывает, а не отдельным элементом.
- Ключи у streaming- и loading-строк.
- Фильтр `visibleMessages` и суммы токенов — под `remember(state.messages)`: экран
  рекомпозится на каждом токене стрима.
- **Три эффекта автоскролла → два.** Тот, что реагирует на новые строки, теперь читает
  `snapshotFlow { listState.layoutInfo.totalItemsCount }`, а не `layoutInfo` в момент запуска:
  `layoutInfo` описывает **последний завершённый** проход раскладки, поэтому прежняя версия
  целилась в строку перед только что добавленной. Второй эффект остался отдельным осознанно —
  рост пузыря при стриминге и появление клавиатуры не меняют число строк, и им нужен мгновенный
  скролл: анимация, перезапускаемая каждым токеном, не доигрывает никогда.

### F3, F4

`state.task!!` → `state.task?.let { task -> … }`. Убраны мёртвый импорт `animateContentSize`
и осиротевший заголовок секции.

### Разбиение файла

`TransitionScreen.kt`: **902 → 384 строки**.

| Файл | Строк |
|---|---:|
| `TransitionScreen.kt` | 384 |
| `TransitionBanners.kt` | 252 |
| `TaskStatePanel.kt` | 202 |
| `TransitionChat.kt` | 154 |

### Тесты

`MessageRenderingTest` — 3 теста на связи, которых компилятор не видит: никто не решает
отрисовку по эмодзи; legacy-константа читается, но не пишется; ключи строк — по идентичности,
не по позиции.

Всего **72 теста, все зелёные**. Проверено мутацией: возврат `startsWith("❌")` роняет
именно тот тест, который это сторожит.

### Остаток

Compose-код тестами не покрыт (нужен `ui-test-junit4` и инструментальный прогон) —
`MessageRenderingTest` проверяет исходники, а не поведение. Оркестратор по-прежнему без тестов
(см. этап 5); швы для этого даёт **этап 7a** — сделано, §14.

---

## 14. Журнал: этап 7 (вариант 7a)

Выбран вариант **7a**: только швы для тестируемости, без переезда в `:core`.
День остаётся самодостаточной папкой; дубликат транспорта на 15 дней сохраняется.
Не закоммичено.

### Швы

| Было | Стало |
|---|---|
| `TransitionApi` — финальный класс | интерфейс `LlmClient`, `TransitionApi` его реализует |
| `TaskRepository` — финальный класс | интерфейс `TaskRepository` + `RoomTaskRepository` |

`InvariantExtractor` отдельного шва не потребовал: он принимает клиента, поэтому подменяется
тем же фейком. (В журналах этапов 5 и 6 я писал про «три шва» — их два.)

### Тесты оркестратора

`AgentOrchestratorTest` — **14 тестов**, `Fakes.kt` — сценарный клиент и репозиторий в памяти.
Всего в модуле **86 тестов, все зелёные**.

Покрыто: полный прогон PLANNING→VALIDATION без участия пользователя; изоляция арбитра
(он получает заглушку, не переписку); отказ арбитра сохраняет план; непарсящийся вердикт —
«недоступен», а не отказ; сырой `[NEXT: EXECUTION]` не открывает EXECUTION; инвариант не
ослабляется повтором; нарушивший ответ не засчитывает шаг; **каждый** запрос начинается с
`user` и роли чередуются; отмена посреди стрима.

### Чего эти тесты НЕ доказывают — и это правка к журналу этапа 5

Прогнал четыре мутации. Две упали как надо:

| Мутация | Падает |
|---|---|
| окно контекста уходит на провод без нормализации | `every request starts on a user turn…` |
| `stop()` не отменяет текущий ход | `stop mid-stream abandons the answer…` |

Две **не упали**:

| Мутация | Результат |
|---|---|
| следующий ход запускается сразу, минуя очередь | все тесты зелёные |
| `stop()` не сливает очередь | все тесты зелёные |

Отсюда честный вывод: **очередь ходов не доказана тестами.** В этапе 5 я написал, что
«один ход за раз стало структурным свойством» — свойство действительно держится, но в
сценариях, которые вообще достижимы, оно держалось **и без очереди**: `onResponseComplete`
и так выбирает ровно одно следующее действие, а следующий ход запрашивается только из
завершения предыдущего. Очередь — защита в глубину, а не починка достижимого бага, и
отличить одно от другого этот стенд не может.

Слив очереди в `stop()` по той же причине не тестируется: чтобы в очереди что-то лежало
в момент остановки, надо попасть в окно между постановкой следующего хода и его подхватом
потребителем — детерминированно на виртуальных часах я это воспроизвести не смог.

### Что осталось

- **7b** отклонён — решение и обоснование записаны в §15.
- Compose по-прежнему без поведенческих тестов (нужен инструментальный прогон).
- Транзакционность `clear()` не покрыта (нужна in-memory Room).

---

## 15. Решение: 7b (перенос инфраструктуры в `:core`) отклонён

**Статус:** отклонено. **Дата:** 2026-08-30. **Пересмотр:** по триггеру ниже.

### Что предлагалось

Поднять в `:core` транспорт (`LlmClient` + Ktor SSE + `StreamChunk` + `MessageDto`) и
логирование вызовов (`LlmCallLog`, `LogExporter`, `LogSharer` + Android-реализация) — около
275 строк из дня-15. `:core` вырос бы со 127 до ~350 строк.

Мотив: транспорт продублирован в **15 днях**, и файлы day-14 и day-15 после нормализации имён
совпадают побайтово. Правка транспорта — это 15 правок.

### Почему отклонено

**1. Экономия гипотетическая.** Проверено по git: у каждого дня с 6-го по 13-й последний коммит —
его собственный. Ни один день ни разу не правился после того, как начался следующий. Дни 1–14 —
замороженные снимки, а не живой код. Никто не пойдёт чинить SSE в дне-7, поэтому «15 правок»
никогда не случатся.

**2. Цена немедленная.** День перестаёт читаться как одна папка. Изменение в `:core` формально
задевает все 15 дней, то есть каждый следующий день наследует риск общей инфраструктуры.
И ломается сам формат: новый день создаётся копированием предыдущей папки — она должна быть
самодостаточной.

**3. Этап ничего не чинит.** Этапы 0–6 закрывали конкретные дефекты: падения, тупики,
400-е от API, потерянные переходы. 7b не закрывает ни одного бага и не открывает ни одного
теста — это чистая дедупликация.

**4. Ценная часть этапа уже взята.** Всё, ради чего этап 7 стоило делать — шов `LlmClient`
и 14 тестов `AgentOrchestrator` — сделано в 7a, без переезда.

### Когда вернуться

Один осмысленный триггер: **транспорт реально нужно менять, и сразу в нескольких днях.**
Наиболее вероятный повод — этап 8 (structured outputs): он трогает и `TransitionDto`, и разбор
тегов, и если под него будет переписываться несколько дней, общий клиент окупится.

Дедупликация сама по себе таким поводом не является.

---

## 16. Журнал: этап 8 — арбитр через structured output (+ E1)

Вердикт арбитра переехал из прозы в схему. Остальные фазы по-прежнему на тегах — **сознательно**.
Не закоммичено.

### Что изменилось

| | Было | Стало |
|---|---|---|
| Канал | `[VERDICT: OK]` в тексте ответа | `output_config.format` с JSON-схемой |
| Разбор | `VERDICT_TAG` + `TagParser.parseVerdict` | `ArbiterProtocol.decode` |
| Промпт | «ответь одной строкой `[VERDICT: …]`» | описание двух полей `approved` / `reason` |
| Транспорт | `callSilent` через `api.stream` | `LlmClient.structured(system, message, schema, maxTokens)` |

Схема — `{approved: boolean, reason: string}` c обязательными `additionalProperties: false`
и явным `required`, как того требуют structured outputs. Отдельный транспорт не понадобился:
с `output_config` ответ приходит теми же текстовыми дельтами, просто это JSON.

### Зачем именно арбитр

Он единственный, у кого **нет прозы**: весь его вывод — решение, оно не стримится в UI
(`callSilent` просто собирал поток) и уже изолировано от диалога.

Это закрывает целый класс отказов из находки **B5**. Раньше в одну ветку с настоящим
«план не готов» попадали: ответ `VERDICT: OK` без скобок, преамбула перед строкой,
обрыв по `max_tokens`. Теперь нечитаемый ответ — это `Unavailable` (баннер с «Повторить»,
план цел), а `Rejected` наступает только когда модель действительно сказала `approved: false`.

### Почему остальные фазы остались на тегах

Урок дня 15 — управляемые переходы: модель предлагает, код располагает. Теги в PLANNING,
EXECUTION и VALIDATION **и есть** этот урок. Арбитр — исключение, подтверждающее правило:
у него нечего показывать пользователю, поэтому нести решение текстом не даёт ничего, а стоит
целого класса ошибок.

Перевод диалоговых фаз (вариант 8-B, tool use) остаётся отложенным: там проза стримится,
и её нельзя убрать в JSON, не сломав эффект печати.

### Тесты

`ArbiterProtocolTest` — 5 тестов. `AgentOrchestratorTest` переведён на новый канал: фейк отдаёт
вердикт через `structured()`, и тест изоляции теперь проверяет сильнее — арбитр **вообще не
появляется в чат-канале**, а не «получает заглушку вместо переписки».

`TagParserTest` похудел с 22 до 18 — четыре теста на разбор
тега вердикта переехали в `ArbiterProtocolTest` как тесты на схему.

### E1 — температура арбитра

Схема гарантирует **форму** ответа, но не его **повторяемость**: арбитр судит по пяти
субъективным критериям, а уходил на API с температурой по умолчанию (1.0) — максимум энтропии.
Один и тот же план мог быть принят и тут же отклонён.

Добавлено поле `temperature` в `TransitionRequest` и `ARBITER_TEMPERATURE = 0.0`. Только для
арбитра: разговорные фазы пишут прозу и законно хотят дефолт. Haiku 4.5 параметр принимает —
он удалён только начиная с Opus 4.7.

Это не гарантия детерминизма, но убирает основной разброс.

### Тест тела запроса — и найденный им баг

`TransitionRequestTest` проверяет допущение, на которое я до этого опирался молча: kotlinx
**не сериализует** свойство, равное значению по умолчанию, поэтому `output_config: null` и
`temperature: null` должны исчезать из тела — иначе обычный ход получил бы 400.

Тест сразу нашёл настоящий баг. У `OutputFormat.type` было значение по умолчанию
`"json_schema"` — и по тому же правилу оно **не попадало на провод**. Запрос арбитра ушёл бы
со схемой, но без дискриминатора, который говорит, как её читать. Починено
`@EncodeDefault(ALWAYS)` — то есть «отправлять всегда, хотя и равно дефолту».

Баг был бы виден только на живом вызове с ключом API, которого у меня нет.

### Итог этапа 8

**89 тестов, все зелёные.** Мутации:

| Мутация | Падает |
|---|---|
| нечитаемый ответ трактуется как отказ | 3 теста |
| схема без `additionalProperties: false` | `the schema is the shape structured outputs require` |
| снять `@EncodeDefault` с `type` | `the Arbiter's request carries both` |
| арбитр без температуры | `the Arbiter sees the plan and the task…` |

### Что из этапа 8 не делалось

- **8-B** — перевод диалоговых фаз на tool use. Развёрнутый план — §17.
- **B1** — бюджет контекстного окна в токенах. Отложено до окончания рефакторинга, §18.

---

## 17. Журнал: этап 8-B — диалоговые фазы через tool use

Управляющий сигнал перестал быть текстом во всех фазах. Теговый протокол удалён целиком:
`TagParser` (193 строки) больше нет, `TAG_RULES` и все fenced-примеры из промптов убраны.

### Что изменилось

| | Было | Стало |
|---|---|---|
| Канал | `[STEP DONE]` в прозе, 7 регекспов | блок `tool_use` рядом с прозой |
| Разбор | `TagParser.parse` / `strip` / `stripPartial` | `AgentTools.decode` → `ToolInvocation` |
| Область действия | любой тег матчился в любой фазе | инструменты выдаются по фазе |
| Промпты | образцы тегов внутри ``` + правило «это образцы» | инструменты описывают себя сами |
| Стриминг | `stripPartial` прятал полутег | текст идёт как есть |

### Главное — не парсинг

`[NEXT: EXECUTION]`, написанный планировщиком, раньше разбирался нормально, и отклонять его
приходилось **правилом** в `TaskMachine`. Теперь планировщику просто не выдают инструмента,
открывающего EXECUTION, — запрос невыразим. «Модель предлагает, код располагает» перестало быть
договорённостью и стало свойством протокола.

Это проверено тестом, а не рассуждением: фейк модели эмитит только те вызовы, что были выданы
турну, поэтому сценарий «планировщик зовёт `report_step_done`» заканчивается записью в
`blockedCalls` и **нулём** отклонённых переходов — отклонять было нечего.

### Набор инструментов

| Фаза | Инструменты |
|---|---|
| PLANNING | `record_invariant`, `propose_plan`, `submit_plan` |
| EXECUTION (обычный ход) | `report_step_done`, `request_replan` |
| EXECUTION (доработка) | `request_replan` |
| VALIDATION | `request_rework`, `submit_review` |
| DONE / IDLE | нет |

Три отличия от плана, все — следствие сверки с кодом:

1. **`request_replan` добавлен.** В плане §17 его не было, но топология содержит ребро
   EXECUTION → PLANNING, у `TaskMachine.transitioned` под него есть отдельная ветка, а
   `TransitionGuard.isRollback` его учитывает. Под тегами оно достигалось только через
   `[NEXT: PLANNING]`, который промпт никогда не предлагал, — живая возможность без документации.
   Не дать инструмент значило бы молча удалить переход; вместо этого он стал явным.
2. **Набор зависит и от режима, не только от фазы.** В доработке шагов не осталось, и
   `TaskMachine` всё равно игнорирует там `StepDone`. Молча игнорируемый запрос заменён на
   запрос, который нельзя сделать.
3. **Закрытие доработки инструмента не получило.** Оно и раньше выполнялось кодом
   (`ReworkFinished`), а `[NEXT: VALIDATION]` в промпте был дублирующей подстраховкой. Убран.

### `strict` — только там, где есть что гарантировать

Инструменты с аргументами объявлены `strict: true` с `additionalProperties: false` и полным
`required`; необязательность полей под strict документация не фиксирует, поэтому «нет значения»
выражается пустым массивом — тот же приём, что `reason: ""` у арбитра.

Инструменты без аргументов флага **не несут**. Гарантия над пустой схемой пуста, а валидность
пары `properties: {}` / `required: []` под strict — как раз тот угол API, который без живого
ключа не проверить. Ровно этот класс ошибок стоил этапу 8-A бага с `@EncodeDefault`.

Поэтому `ToolDto.strict` имеет тип `Boolean?` с дефолтом `null`: kotlinx выбрасывает свойство,
равное дефолту, значит `true` уходит на провод всегда, а отсутствие остаётся отсутствием.

### Наблюдаемость — сигнал ушёл из `rawResponse`

Под тегами управление было внутри текста ответа и попадало в экспорт бесплатно. Теперь — нет.
`LlmCallLog` получил два поля: `offeredTools` (что фазе разрешили) и `toolCalls` (что она
вызвала, с сырыми аргументами). Без этого экспорт перестал бы отвечать на вопрос, почему задача
сдвинулась.

### Тесты

**97 тестов, все зелёные.** `TagParserTest` (18) удалён; появились `AgentToolsTest` (12) и
`TransitionApiStreamTest` (5).

Последний — главное добавление. Фейк модели подменяет `LlmClient` целиком, поэтому разбор SSE
не проверялся **ничем**: `content_block_start` с блоком `tool_use`, накопление `input_json_delta`
по индексу блока, выдача на `content_block_stop`. Для него добавлена тестовая зависимость
`ktor-client-mock`, и `TransitionApi` теперь гоняется на консервированном теле ответа, взятом
по форме из документации по стримингу. Один из тестов — два параллельных вызова с чередующимися
дельтами: без разделения по индексу буферы сливаются, и это единственное, что такую ошибку ловит.

### Мутации

Прогнано четырнадцать; убиты все.

| Мутация | Падает |
|---|---|
| планировщику выдан `report_step_done` | 3 теста |
| собранный вызов не отправляется | 3 теста |
| один буфер на все вызовы вместо буфера на индекс | `two calls streaming at once do not bleed…` |
| пустые аргументы отдаются как `""`, а не `{}` | `a call with no arguments still arrives…` |
| нечитаемый вызов тихо отбрасывается | `an unreadable call is surfaced…` |
| пустой список инструментов уходит как `[]` | `tools travel with the request…` |
| в доработке выдан `report_step_done` | 2 теста |
| лог перестаёт писать вызовы | `the log records both what was offered…` |
| `propose_plan` теряет `strict` | `strict follows from whether the tool takes arguments` |
| `record_invariant` теряет `additionalProperties:false` | то же |
| `submit_plan` начинает заявлять `strict` | то же |
| снят guard на пустой текст в проверке инвариантов | `a control-only turn is not accused…` |
| ветка сбоя перестаёт писать вызовы | `a stream that breaks after signalling…` |

Последние три — результат исправления. В первой версии оба теста про `strict` выводили ожидание
из того же поля, которое проверяли (`filter { it.strict == true }`), и мутация «убрать флаг»
выжила: тул просто выпадал из выборки. Тест переписан от схемы — есть ли у инструмента свойства.

### Ревью диффа — и две находки, которые оно не должно было отбросить

Дифф прогнан тремя независимыми линзами (провод / оркестрация / протокол), каждая находка отдельно
проверена на опровержение. Девять находок, все опровергнуты — восемь из них по основанию
«поведение существовало и до диффа». Для двух это оказался неверный ответ, и обе стоило починить.

**1. Ход без прозы обвинялся в нарушении инварианта.** Инвариант с `required` считает пустую
строку нарушением, поэтому ответ, состоящий из одного вызова `report_step_done`, отправлялся
переписывать текст, которого не писал, — а сообщённый шаг по дороге терялся. Дыра действительно
была и под тегами (ответ из одного `[STEP DONE]` после `strip` давал `""`), но там это требовало
вырожденного ответа. Здесь ход-только-сигнал — форма, которую протокол поддерживает намеренно:
я сам добавил под неё ветку и тест. Диff превратил редкий случай в ожидаемый.
Починка — `if (text.isBlank()) return false`: проверять нечего, когда ничего не написано.

**2. Ветка сломанного стрима теряла вызовы из лога.** Строка не менялась — но поле `toolCalls`
появилось в этом же диффе, так что «строка не менялась» ничего не доказывает. Стрим, успевший
отдать сигнал и оборвавшийся, терял его полностью: ход брошен, никто на сигнал не действует, и
лог — единственное место, где он мог сохраниться. Ровно та наблюдаемость, ради которой поле и
заводилось.

Обе находки нашлись потому, что линзы пересекались: первую независимо сообщили две из трёх.
Урок про сам стенд: вопрос «внесено ли это диффом» — не то же самое, что «дефект ли это», и
опровергатель, отвечающий на первый, спокойно пропускает второе.

### Чего 8-B не решает — и это по-прежнему верно

Фаза всё ещё может попросить семантически неверное: сообщить о шаге дважды, закрыть проверку
раньше времени. `TaskMachine`, четыре гарда и `TransitionGuard` остаются нужны — работа этапа 3
не пропала. Изменился канал, не правила.

### Не проверено

Живого вызова не было — API-ключа нет. Проверено всё, что проверяется без него: форма запроса
(сериализация `tools` и `strict`), форма ответа (разбор SSE на теле из документации), поведение
оркестратора. Незакрытым остаётся только то, что зависит от реального поведения модели: станет
ли Haiku 4.5 вызывать инструменты так же охотно, как писала теги.


## 18. Отложено до окончания рефакторинга: B1 — бюджет контекста в токенах

**Статус:** сознательно отложено. Не баг — настройка цены и качества.

### О чём речь

Модель не помнит переписку: каждый запрос отправляет нужную историю заново. Поэтому шлётся не
весь диалог, а «окно» — последние сообщения:

```kotlin
.takeLast(WINDOW_SIZE)   // WINDOW_SIZE = 10
```

Проблема в том, что **сообщение — не единица размера**. Одно может быть «продолжаем» (5 токенов),
другое — ответ исполнителя на 8000. Значит «10 сообщений» — это где-то между 200 и 80 000 токенов,
и ограничение не ограничивает ничего предсказуемого.

Бюджеты на выход по фазам разные (PLANNING 4096, EXECUTION 8192, VALIDATION 2048), поэтому одна и
та же десятка означает очень разный объём: валидация тратит порядка 50 000 входных токенов, чтобы
произвести 2 000. Контекста Haiku 4.5 (200 000) хватает — ничего не падает.

### Где действительно плохо — экстрактор памяти (E5)

```kotlin
val messages = store.value.messages.filter { it.phase == phase }.map { it.toApiDto() }
```

Здесь **окна нет вообще** — уходит вся фаза целиком, и так **дважды** на каждое сообщение
пользователя (профиль + рабочий контекст). Единственное место в модуле без какой-либо границы.

Плюс эти два вызова идут мимо `streamResponse`, поэтому их нет в `callLogs`: экспортированный лог
недосчитывает по два реальных вызова API на ход.

### Как это делать, когда дойдут руки

**Не через `count_tokens`.** Этот endpoint бесплатен (проверено в документации Anthropic:
«Token counting is free to use», отдельный лимит 2000 запросов в минуту), но он:

- добавляет HTTP-round-trip перед каждым вызовом — задержку видит пользователь;
- возвращает **оценку** («The token count is an estimate»).

А у нас **точные числа уже есть**: API возвращает фактический расход с каждым ответом, и модуль
его сохраняет — `ChatMessage.outputTokens` это буквально размер сообщения, `LlmCallLog.inputTokens`
последнего вызова — точный размер окна, которое только что ушло.

Поэтому правильный вариант — **набирать окно по уже записанным числам**, без единого нового
запроса. Порядок работ:

1. Дать окно экстрактору памяти — там, где его нет вовсе.
2. Заменить `WINDOW_SIZE = 10` на бюджет в токенах, свой для фазы.
3. `count_tokens` — только если понадобится узнать размер того, чего мы ещё не отправляли.

`count_tokens` силён, когда чисел нет: влезет ли PDF, сравнить токенайзеры двух моделей перед
миграцией, прикинуть стоимость заранее. У нас история — это наши же прошлые ответы с уже
измеренным размером.
