# ReiboLink 0.1.6 原生库清单

数据来自已签名通用 APK 的 lib 目录。SHA-256 针对 APK 内每个解压后的文件。两种架构的运行环境随 youtubedl-android 0.18.1 提供，构建方式与源码见 [第三方组件](../THIRD_PARTY.md)。

| 架构 | 文件 | SHA-256 |
| --- | --- | --- |
| arm64-v8a | libffmpeg.so | `1b8d5c371ea79e6e7a1930b31f2ad6a2731e48d75ceddc9c36dffda6e0092401` |
| arm64-v8a | libffmpeg.zip.so | `4664a895283f9f31786be39b0c484c1f96631f02c7c7f9c70a4a4a2da324a092` |
| arm64-v8a | libffprobe.so | `a4d4a6d1562aa87934e99ee1a43f8090ec1040659cedb667d6edf3aa08408c5e` |
| arm64-v8a | libpython.so | `58ba29cfc5a6d88281c07b2b480fb1d8cce1b78f280b002347f792cfd9cf5901` |
| arm64-v8a | libpython.zip.so | `7edecb6c9bd3a94456168d44911d8aea9f917bedef90c320a29500d92ac3eb62` |
| arm64-v8a | libqjs.so | `a0fe160a8cd76eec34132f945664856e96687d701e3b1ff28dff44ea1fad13bc` |
| x86_64 | libffmpeg.so | `37418c3df1dcf7303fc5b9ec30e6c615dc85110893b57cb070771b19349c55b7` |
| x86_64 | libffmpeg.zip.so | `79a442979bfc0363fcdd7e47f75daf022891e84fc01f3fdd866af785d22321ef` |
| x86_64 | libffprobe.so | `5ca32e9d8514ed21a63510a3cba268db1e2c43ad13fb39e895a32e23127734f2` |
| x86_64 | libpython.so | `894dd7e4f8dcc47dd8e87b5d2696e0e6eb03d125683e8b81475682fb8f619e87` |
| x86_64 | libpython.zip.so | `27caa316e09681ada860fdb6b35c1914e541e266e674141361758ac127fe2f15` |
| x86_64 | libqjs.so | `d295c3d13f5cbd17ac8de1a4e4352ac7099617e3cfa2706977a7c2ac7092b487` |

## libffmpeg.zip.so · arm64-v8a 与 x86_64

归档内 usr/lib 顶层共享库与别名，未展开 Python 标准库子目录。

~~~text
libOpenCL.so
libOpenCL.so.1
libOpenSLES.so
libSvtAv1Enc.so
libandroid-glob.so
libandroid.so
libaom.so
libass.so
libavcodec.so
libavcodec.so.61
libavcodec.so.61.19.101
libavdevice.so
libavdevice.so.61
libavdevice.so.61.3.100
libavfilter.so
libavfilter.so.10
libavfilter.so.10.4.100
libavformat.so
libavformat.so.61
libavformat.so.61.7.100
libavutil.so
libavutil.so.59
libavutil.so.59.39.100
libbluray.so
libbrotlicommon.so
libbrotlidec.so
libbrotlienc.so
libbz2.so
libbz2.so.1.0
libbz2.so.1.0.8
libcharset.so
libdav1d.so
libffi.so
libfftw3.so
libfftw3_threads.so
libfftw3f.so
libfftw3f_threads.so
libfftw3l.so
libfftw3l_threads.so
libfontconfig.so
libfreetype.so
libfribidi.so
libgio-2.0.so
libgio-2.0.so.0
libgio-2.0.so.0.8600.0
libgirepository-2.0.so
libgirepository-2.0.so.0
libgirepository-2.0.so.0.8600.0
libglib-2.0.so
libglib-2.0.so.0
libglib-2.0.so.0.8600.0
libgme.so
libgmodule-2.0.so
libgmodule-2.0.so.0
libgmodule-2.0.so.0.8600.0
libgmp.so
libgmpxx.so
libgnutls-dane.so
libgnutls.so
libgnutlsxx.so
libgobject-2.0.so
libgobject-2.0.so.0
libgobject-2.0.so.0.8600.0
libgraphite2.so
libgthread-2.0.so
libgthread-2.0.so.0
libgthread-2.0.so.0.8600.0
libharfbuzz-cairo.so
libharfbuzz-gobject.so
libharfbuzz-subset.so
libharfbuzz.so
libhogweed.so
libhogweed.so.6
libhogweed.so.6.11
libiconv.so
libidn2.so
liblcms2.so
liblzma.so
liblzma.so.5
liblzma.so.5.8.1
libmediandk.so
libmp3lame.so
libmp3lame.so.0
libmpg123.so
libnettle.so
libnettle.so.8
libnettle.so.8.11
libogg.so
libopencore-amrnb.so
libopencore-amrwb.so
libopenmpt.so
libopus.so
libout123.so
libpcre2-16.so
libpcre2-32.so
libpcre2-8.so
libpcre2-posix.so
libpng.so
libpng16.so
libpostproc.so
libpostproc.so.58
libpostproc.so.58.3.100
librav1e.so
librav1e.so.0
librav1e.so.0.8.1
librubberband-jni.so
librubberband.so
libsamplerate.so
libsharpyuv.so
libsodium.so
libsoxr-lsr.so
libsoxr.so
libsrt.so
libssh.so
libswresample.so
libswresample.so.5
libswresample.so.5.3.100
libswscale.so
libswscale.so.8
libswscale.so.8.3.100
libsyn123.so
libtheora.so
libtheoradec.so
libtheoraenc.so
libudfread.so
libunistring.so
libv4l1.so
libv4l2.so
libv4l2rds.so
libv4lconvert.so
libvidstab.so
libvmaf.so
libvo-amrwbenc.so
libvo-amrwbenc.so.0
libvo-amrwbenc.so.0.0.4
libvorbis.so
libvorbisenc.so
libvorbisfile.so
libvpx.so
libvpx.so.11
libvpx.so.11.0
libvpx.so.11.0.1
libwebp.so
libwebpdecoder.so
libwebpdemux.so
libwebpmux.so
libx264.so
libx264.so.164
libx265.so
libxml2.so
libxml2.so.16
libxml2.so.16.0.6
libxvidcore.so
libxvidcore.so.4
libxvidcore.so.4.3
libz.so
libz.so.1
libz.so.1.3.1
libzimg.so
libzmq.so
v4l1compat.so
v4l2convert.so
~~~

## libpython.zip.so · arm64-v8a 与 x86_64

归档内 usr/lib 顶层共享库与别名，未展开 Python 标准库子目录。

~~~text
libandroid-posix-semaphore.so
libandroid-support.so
libbz2.so
libbz2.so.1.0
libbz2.so.1.0.8
libc++_shared.so
libcrypt.so
libcrypto.so
libcrypto.so.3
libcurses.so
libcurses.so.6
libcurses.so.6.5
libexpat.so
libexpat.so.1
libexpat.so.1.11.1
libffi.so
libform.so
libform.so.6
libform.so.6.5
libformw.so
libformw.so.6
libformw.so.6.5
libgdbm.so
libgdbm_compat.so
libhistory.so
libhistory.so.8
libhistory.so.8.3
liblzma.so
liblzma.so.5
liblzma.so.5.8.1
libmenu.so
libmenu.so.6
libmenu.so.6.5
libmenuw.so
libmenuw.so.6
libmenuw.so.6.5
libncurses.so
libncurses.so.6
libncurses.so.6.5
libncursesw.so
libncursesw.so.6
libncursesw.so.6.5
libpanel.so
libpanel.so.6
libpanel.so.6.5
libpanelw.so
libpanelw.so.6
libpanelw.so.6.5
libpython3.12.so
libpython3.12.so.1.0
libpython3.so
libreadline.so
libreadline.so.8
libreadline.so.8.3
libsqlite3.so
libsqlite3.so.0
libsqlite3.so.3.50.4
libssl.so
libssl.so.3
libtermcap.so
libtermcap.so.6
libtermcap.so.6.5
libtic.so
libtic.so.6
libtic.so.6.5
libtinfo.so
libtinfo.so.6
libtinfo.so.6.5
libz.so
libz.so.1
libz.so.1.3.1
~~~
