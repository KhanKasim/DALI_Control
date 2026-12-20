# DALI Control 1.0 — implementation plan

Status: in development
Base: feature/relays-scenes-tablet-ui (0.4.0)
Release branch: release/1.0-redesign

## Release constraints
- Version 0.4.0 is frozen. Do not make further changes to its branch or release.
- All 1.0 work stays on this branch until user acceptance.
- Keep existing DCL-02 Modbus TCP protocol, lamp/group/scene/relay behavior, configuration import/export, password protection, and journal unless a change is required by the approved 2.0 interface specification and is agreed.
- Target: 11-inch Android tablet in landscape orientation.

## Navigation
Approved target top-level navigation:
1. Свет
2. Медиацентр
3. Проектор
4. Настройки

Реле is managed from the Настройки service menu, not as a top-level tab.

Группы, Светильники, and Сцены are managed from the Настройки service menu and are not top-level tabs. Scenes selected for the Свет screen are displayed as tiles directly below the ВСЕ tile.

Under Настройки, network connection settings are grouped in a separate Сеть submenu: Свет (DCL-02 connection), Медиацентр, and Проектор.

## Backlog review

| ID | Original approved change | 1.0 disposition |
|---|---|---|
| CHANGE-001 | Remove the gear button from the home screen; keep Настройки in the main menu. | Implemented in 1.0 navigation: home gear removed; Настройки remains a top-level destination. |
| CHANGE-002 | Landscape-only orientation. | Implemented: Activity is locked to landscape. |
| CHANGE-003 | Back buttons in service sections return to the service menu without asking for the password again. | Preserved: Android Back from Connection, Configuration, Journal, and Diagnostics returns to Настройки without repeating password authentication; the tablet also has persistent navigation. |
| CHANGE-004 | Show selected individual luminaires on the home screen. | Superseded by a dedicated Светильники screen. The exact Пульт content follows the approved interface specification. |
| CHANGE-005 | Move group and scene setup into the service menu. | Re-approved in the revised navigation: Группы, Светильники, and Сцены are accessible from Настройки, not top-level tabs. |
| CHANGE-006 | Home screen contains Lights/Groups/Scenes control and launch areas. | Superseded by the new six-section architecture and redesigned Пульт. |

Superseded items are retained for history and are not deleted from the backlog.

## Additional approved technical backlog

| ID | Task | Agreed implementation scope | Status |
|---|---|---|---|
| TECH-001 | Use one TCP session for manual individual-lamp commands. | In manual individual-lamp control, send the write command and read/verify the resulting lamp status sequentially over one TCP connection, following the successful single-session approach used for relay K1. Preserve the existing Modbus request format, register addresses, status decoding, and scene activation logic. | Implemented in source for 1.0.14: `setLamp()` and `setLampBrightness()` now perform FC16 write and FC23 status read sequentially inside `withSession`. Build authorized on 2026-12-20; awaiting GitHub Actions result and hardware verification. |
| UI-001 | Correct the Journal screen layout. | Keep the controller/Wi-Fi/clock status row in its normal fixed position above tab navigation; do not move or duplicate it inside the Journal page. Give the journal text area all available vertical space between the action buttons and the bottom boundary, with an explicit full-width layout and independent scrolling. Preserve text selection and copy functionality. Review the result on the 11-inch landscape tablet. | Implemented in source for 1.0.14: the status row remains in `baseScreen()` above tabs; Journal no longer reparents it, and the log uses a full-width independently scrolling area below full-width action buttons. Awaiting build and 11-inch tablet verification. |
| UI-002 | Revise top-level navigation and add media-device tabs. | Target top-level tabs: Пульт, Медиацентр, Проектор, Настройки. Remove Реле, Группы, Светильники, and Сцены from top-level navigation; keep their management screens accessible from the Настройки service menu. Relay management is already present in the service menu. Add Медиацентр and Проектор tabs. Add separate Настройки service-menu entries for configuring each device connection. Detailed content and connection behavior can be finalized later. | Implemented in 1.0.13 and verified in source plus successful GitHub Actions build (run 50618578957, artifact DALI-Control-debug). Physical tablet layout verification remains pending. Device content and connection fields remain intentionally deferred. |
| UI-003 | Allow selected scenes to appear on Пульт. | Add a «Показывать на пульте» checkbox to the scene editor. When enabled, show that scene as a tile directly below the ВСЕ tile on Пульт; when disabled, keep the scene available in scene management but hide it from Пульт. Persist the setting through configuration save, import, and export. | Implemented in 1.0.12; source review confirms checkbox, home-screen filtering, local persistence, and import/export fields. 1.0.13 build succeeded. Physical tablet verification remains pending. |
| CFG-001 | Persist media-center and projector settings in the app configurator. | Add dedicated media-center and projector settings to the shared DALI Control configuration model/store. Include both sections in configuration save/load and in the existing configuration export/import flow, so settings survive app restarts and can be transferred with the rest of the configuration. Define the actual device parameters and connection/control behavior with the user before implementation. | Recorded in backlog on 2026-12-20; implementation deferred until the settings fields and device behavior are agreed. |
| CTRL-001 | Make the ВСЕ tile control relays as well as luminaires. | The ВСЕ tile controls all luminaires and all four relays together. Relay behavior follows the selected brightness level: below 50%, all relays OFF; at 50% and above, all relays ON. Keep this rule specific to the ВСЕ tile; do not alter scene relay assignments or individual relay controls. | Implemented in source on 2026-12-20: one relay batch operation reads current states, writes all four only when needed, then reads back and verifies. Build and hardware verification pending. |\n| SYS-001 | Automatically restore the last commanded states after startup. | Remove the user-facing restore toggle and manual Save button. Save the last selected lamp levels and known relay states automatically; after app launch wait 5 seconds, then restore the saved states through the existing control methods. | Implemented in source for 1.0.17; GitHub Actions run 50633779969 succeeded and artifact DALI-Control-debug was verified. Hardware verification pending. |\n| MON-001 | Display actual lamp state and fault flags. | Read all configured lamp statuses after startup and after control operations. Show actual ON/OFF state separately from selected command and display driver/lamp fault flags on lamp cards and diagnostics. Periodic polling interval remains to be agreed. | Implemented in source for 1.0.17 for startup and post-command reads; GitHub Actions run 50633779969 succeeded and artifact DALI-Control-debug was verified. Periodic polling deferred pending interval agreement; hardware verification pending. |
| UI-004 | Add a password-protected Service submenu under Настройки. | Create a separate «Сервисное меню» entry in Настройки. Move «Сменить пароль», «Диагностика», «Журнал», and «Конфигурация» into that submenu. Require the existing service password to enter it; if no password exists, use the existing password-setup flow. Keep other settings/service destinations outside this protected submenu. Back navigation from its child screens returns to the protected submenu; Back from the submenu returns to Настройки. | Implemented in source on 2026-12-20 in `release/1.0-redesign`; build and tablet verification pending. |
| UI-005 | Rename the home tab and group device connection settings under Сеть. | Rename the top-level «Пульт» tab and home-screen title to «Свет». In Настройки, rename «Подключение» to «Свет» and move it together with «Медиацентр» and «Проектор» device settings into a new «Сеть» submenu. Preserve existing settings screens and ensure Back navigation from each device settings screen returns to Сеть, and Back from Сеть returns to Настройки. | Implemented in source on 2026-12-20 in `release/1.0-redesign`; build and tablet verification pending. |

## Implementation stages
1. Port the approved interface specification v2.0 and revised navigation.
2. Complete navigation and all four approved top-level sections.
3. Preserve existing control and configuration logic.
4. Review layout on tablet-sized landscape displays.
5. Build with GitHub Actions; verify APK archive integrity.
6. User tests on the actual 11-inch tablet and DCL-02 hardware before release approval.

## Current implementation notes
- Current source version: 1.0.17; version code 32. The 1.0.14 build has intentionally not been started pending separate authorization.
- Android orientation locked to landscape.
- GitHub Actions includes this release branch; 1.0.13 build run 50618578957 succeeded and uploaded DALI-Control-debug.
- Top-level navigation contains Свет, Медиацентр, Проектор, Настройки. Группы, Светильники, Сцены, and Реле are managed from Настройки. The new Сеть submenu contains Свет (DCL-02 connection), Медиацентр, and Проектор settings. Media-center and projector screens/settings remain placeholders; detailed content and connection behavior remain deferred.
- UI-001 and TECH-001 source changes are committed on this branch for 1.0.14; tablet and hardware verification remain pending.
- Home screen title is ПУЛЬТ; duplicate gear button removed.
- No claim of hardware or physical-tablet validation until user testing.


Release note: version 1.0.17 (versionCode 32) adds automatic state restoration 5 seconds after startup, removes the restore toggle and Settings Save button, and adds startup/post-command lamp status and fault display. GitHub Actions run 50633779969 succeeded; artifact DALI-Control-debug (ID 17369187577, 930870-byte APK) passed ZIP integrity verification. Periodic polling and hardware verification remain pending.
