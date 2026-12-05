# TaskTrack Desktop 1.0

TaskTrack is an offline Java desktop application for tracking assignments across courses. Record a title, course, local due time and priority. Use the main window to filter, edit, delete or undo completion. Open 桌面倒计时 for the first three unfinished items, ordered by deadline, priority and creation order. Completed tasks remain in the main list. The progress bar shows the share of the final 48 hours remaining. Course completion uses all assignments in the selected course.

## Run

Install Java 8 or later. Download and extract the release ZIP. Double-click Start-TaskTrack.cmd on Windows or run `java -jar TaskTrack.jar` on a desktop with Java. Use Start-Demo.cmd or `java -jar TaskTrack.jar --demo` to try four fictional assignments in a fresh temporary folder. Each demo launch starts over. In normal mode your records are stored in your own user directory. Back up the data file while the window is closed. Access to your OS account or copied files can expose assignment titles. Keep private courses off a shared display.

## Reproduce the checks from source

Build with `powershell -File scripts/build.ps1` (Windows) or `sh scripts/build.sh`. Run `powershell -File scripts/test.ps1` or `sh scripts/test.sh`. The Windows desktop checks use 200 synthetic records: run `scripts/desktop-check.ps1` and `scripts/startup-check.ps1` with a graphical session and JDK installed. The 60-second refresh check takes about a minute. A classroom demonstration measures local behavior; usability with real students remains to be evaluated.

## Data and timing

Completion takes precedence. For unfinished assignments, a negative remaining duration is overdue, zero through 48 hours inclusive is due soon, and anything later is upcoming. No account, network service, cloud synchronization or Moodle credentials are required. Closing the application stops the timer. On returning to a window, deadlines are recalculated from the current clock. Personal records and questionnaire responses are excluded from the public release.
