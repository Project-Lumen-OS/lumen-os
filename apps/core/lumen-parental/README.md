# lumen-parental

The stock parent page of XGIMI Home (家长设置, `com.xgimi.childmode`, XgimiHome_release838 on the Z9X dump) rebuilt
for Lumen, one module for every model that has the row:

| stock (XGIMI Home child mode) | Lumen |
|---|---|
| 儿童锁 child lock switch, closing it drops every control | `ParentalState.lockOn` |
| 解锁方式 方向键密码 remote arrow key password (4 keys) | `PinCode`, `PinActivity` |
| 手机安全密码 phone password over the XGIMI app (cloud) | not offered (no XGIMI cloud) |
| 找回密码 / 答题解锁 forgotten password, answer a question | `Quiz` (multiple choice) |
| 管控范围 仅儿童模式 / 全局 control range | `ControlRange` |
| 单次使用时长, rest 10 minutes after it | `sessionMin`, `ParentalRules.REST_MIN` |
| 全天使用时长 daily time | `dailyMin` |
| 开机需要密码验证 password at power on | `bootPin` |
| 开机后自动进入儿童模式 child mode at power on | `bootChild` |
| child tab of XGIMI Home (cloud kids channel) | child mode: Home shows only the apps the parent picked |
| 护眼 rows (eye mode, anti eye shot, timed rest) | none: the eye protection of the projector is a page of the same menu (the stock page stands in its launcher and points to Settings) |
| 宝贝资料, 个性化推荐, 禁看内容 (cloud) | not offered |

Single session choices are the stock list (`SettingActivity.timeList`: off, 20, 30, 40, 50, 60 min). The daily list of
stock comes from its cloud, so this one is ours: 1, 1.5, 2, 3, 4 h.

Two halves: this module is what Lumen Home and the projector menu share (the state, the rules, the password
letters, the questions, `ParentalClient` with the provider contract); the Home side (`ParentalProvider`, `Parental`,
`PinActivity`, `RestActivity`, `UsageService`, the old address `ParentalActivity`) lives in
`apps/home/src/org/lumen/parental`, so the projector apps never carry Home's screens and service.

## The door

One policy for every way to an app or an HDMI input. Home asks the lock before it starts one (`Parental.guard`). Whoever starts one by another way (the
voice, a key of the remote, the menu, the recent apps, Files, the Store, the network) does this:

1. `ParentalClient.open(c, key)`: true at once when the lock has nothing against it. That is the case nearly always, it waits for nobody and may be asked
   on the main thread. It reads `LockSign`, a short text in `Settings.Global` that Home writes with every change of the lock. The sign can only say yes.
2. Else `ParentalClient.door(c, key, then)`, not on the main thread: `OPEN` starts it, `ASKED` leaves it to the password screen, which starts `then`,
   `UNKNOWN` (Home does not answer) starts nothing.

The key of an app is its package. The key of an input is `input:` and the id of the input of its **HDMI port**, also for a CEC device on that port, which has
an input of its own.

The projector app can be newer than Home, for Lumen Core comes through the Store. A Home of before the door only tells its state: what the lock keeps
closed then stays closed (`UNKNOWN`), everything else opens.

The last word on an input has the HDMI viewer (apps/tvinput, `HdmiDoor`): it asks with `ParentalClient.enter` before it tunes. So a new way to an input is
closed without a line of its own. The question of a caller is there so that it says the truth. The password gives one entry (`Opening`), which the
viewer takes: it is typed once, though two have asked.

`ParentalRules.asks` is the whole rule: the parent's picks are free, but not before the password of the power on is typed and not when the time is used up.
What begins with a power on (that password, child mode) holds before Home has seen the start, for the sign has the mark of the start in it.

An app that takes this module gets the permission and the query for Home's provider with it (`manifest/lumen-parental.xml`).

Storage: Home's device protected preferences (`lumen_parental`), the password only as a salted SHA-256. The sign has no password, no use of the day and
no names of apps in it, for every app can read it.
Tests: `./gradlew :lumen-parental:check`.
