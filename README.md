# polka <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="40" align="center" alt="">

music player for android. plays the files on your phone

<img src="showcase.jpg" width="300" alt="albums in polka">

it's a fork of [auxio](https://github.com/OxygenCobalt/Auxio). i liked how it handles music, but the interface felt slow on my phone, so i rewrote it.

what's different:

- new interface, simple and fast
- albums as tiles, you pick the size and spacing
- random album order, new one every time
- album shuffle: albums go in random order, songs inside don't
- hold next to skip the whole album
- star ratings, half stars too
- proper black theme
- can ignore kde connect when media button

ratings are kept in the app. pick a folder and polka also saves them there as json after every change, and picks up a ratings backup from [dopamine](https://github.com/digimezzo/dopamine) if you put one there.

## build

you need jdk 21, the android sdk with ndk, and cmake.

    git clone --recurse-submodules https://github.com/jonson-zero/Polka
    cd Polka
    ./gradlew app:packageFast

## credits

most of the hard stuff (reading tags, playback, the library) is by alexander capehart and the auxio contributors. thanks to them.
