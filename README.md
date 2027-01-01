# Sam net

VPN رایگان اندروید با هسته‌های متن‌باز (Xray، sing-box، WARP، Tor، Psiphon و…)، ساب، کانفیگ‌های رایگانِ تست‌شده و رابط فارسی.

## نصب
1. از بخش [Releases](https://github.com/samnetapp/SamNet/releases/latest) فایل `SamNet-1.0.0-universal.apk` را دانلود کنید (برای همه گوشی‌های arm64 و armv7، اندروید ۷ به بالا).
2. اگر گوشی اجازه نداد، «نصب از منابع ناشناس» را برای مرورگر یا فایل‌منیجر روشن کنید.
3. اپ را باز کنید و اولین بار اجازه VPN را تأیید کنید.
4. دکمه اتصال را بزنید؛ حالت خودکار سریع‌ترین کانفیگ‌های تست‌شده را انتخاب می‌کند.

به‌روزرسانی‌ها همیشه در همین صفحه Releases منتشر می‌شوند.

## پنل مدیریت
اپ فهرست کانفیگ‌ها، ساب‌ها، منابع، پروکسی‌های تلگرام، آیتم‌های استور و اطلاعیه‌ها را از فایل [`manifest.json`](manifest.json) همین مخزن می‌خواند.
این فایل با صفحه [پنل مدیریت](https://samnetapp.github.io/SamNet/) (پوشه `docs/`) ویرایش می‌شود. پنل با توکن گیت‌هابِ خود مدیر کار می‌کند و هیچ رمز یا توکنی در مخزن نیست.

## ساخت از سورس
- Android Gradle Plugin 9.x، JDK 17، SDK 37.
- هسته‌های از پیش ساخته‌شده در مخزن نیستند. آن‌ها را از منبع اصلی بسازید یا بگیرید و بگذارید در:
  - `app/libs/libv2ray.aar` (AndroidLibXrayLite)، `app/libs/tor-android.aar`
  - `app/src/main/jniLibs/<abi>/lib*.so` (sing-box، Aether، Psiphon، lyrebird، snowflake، usque، wireproxy-awg، dnstt، MasterDnsVPN، StormDNS، CottenDNS، Soar)
- تغییرات Sam net روی برنامه‌های Go در `cores/patches/` است.
- برای امضا، `keystore/keystore.properties` خودتان را بسازید (در مخزن نیست).

## مجوزها و اعتبار
کد خود Sam net در این مخزن است. اپ از این نرم‌افزارهای متن‌باز با مجوز خودشان استفاده می‌کند. برنامه‌های «جدا» به‌صورت پروسه مستقل اجرا می‌شوند. سورس کامل نسخه‌های GPL/AGPL از لینک‌ها و نسخه‌های زیر در دسترس است.

| جزء | نسخه | مجوز | سورس |
|---|---|---|---|
| Xray-core | 26.12.31 | MPL-2.0 | https://github.com/XTLS/Xray-core |
| AndroidLibXrayLite (libv2ray) | 26.12.31 | LGPL-3.0 | https://github.com/2dust/AndroidLibXrayLite |
| sing-box (جدا، بدون تغییر) | 1.14.13 | GPL-3.0-or-later | https://github.com/SagerNet/sing-box/tree/v1.14.13 |
| Aether (جدا، بدون تغییر؛ در اپ «Nova») | 2.5.0 | AGPL-3.0 | https://github.com/CluvexStudio/Aether/tree/v2.5.0 |
| psiphon-tunnel-core ConsoleClient (جدا) | 515c936 | GPL-3.0 | https://github.com/Psiphon-Labs/psiphon-tunnel-core |
| tor / tor-android | 0.4.9.18 | BSD-3-Clause | https://gitlab.torproject.org/tpo/core/tor · https://github.com/guardianproject/tor-android |
| lyrebird (جدا) | 0b5d00a | BSD-3-Clause (بخشی GPL-3.0) | https://gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/lyrebird |
| snowflake (جدا) | 2a60d8d | BSD-3-Clause | https://gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/snowflake |
| usque (جدا) | 671805c | MIT | https://github.com/Diniboy1123/usque |
| wireproxy-awg + amneziawg-go (جدا) | 1.0.18 | ISC / MIT | https://github.com/artem-russkikh/wireproxy-awg · https://github.com/amnezia-vpn/amneziawg-go |
| dnstt (جدا) | 0c5c52a | CC0 | https://www.bamsoftware.com/software/dnstt/ |
| MasterDnsVPN (جدا) | f6432df | MIT | https://github.com/masterking32/MasterDnsVPN |
| StormDNS (جدا) | a9a8e92 | MIT | https://github.com/nullroute1970/StormDNS |
| CottenDNS (جدا) | ac8e86e | MIT | https://github.com/TaJirax/cottenDNS |
| Soar (Lantern) | 5beedbb | Apache-2.0 | https://github.com/getlantern/soar |
| geoip/geosite | — | GPL-3.0 / MIT | https://github.com/Loyalsoldier/v2ray-rules-dat · https://github.com/v2fly/domain-list-community |
| فونت Vazirmatn | 33.003 | OFL-1.1 | https://github.com/rastikerdar/vazirmatn |
| ZXing، AndroidX، Compose، Kotlin | — | Apache-2.0 | — |

Sam net با sing-box، Aether، Psiphon، Tor Project، Cloudflare یا هیچ‌کدام از سرویس‌های نام‌برده وابسته نیست. کانفیگ‌های رایگان از فهرست‌ها و کانال‌های عمومی دیگران جمع می‌شوند و Sam net آن سرورها را اداره نمی‌کند.
متن کامل مجوزها در اپ: تنظیمات ← مجوزها.
