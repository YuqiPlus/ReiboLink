package dev.linkcatch.app.extract.china

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class ChinaLinksTest {
    private val post = "7700000000000000001"
    private val note = "6abcdef00000000000000001"
    private val signed = "xsec_token=A%2BB%3D%2F&xsec_source=pc_share&tag=x&tag=y"

    private fun checkLink(input: String, expected: String) {
        val link = ChinaLinks.normalize(input.toHttpUrl())
        assertEquals(input, expected, link.toString())
        // The extractor processes ShareLinks output a second time.
        assertEquals(link, ChinaLinks.normalize(link))
    }

    @Test fun shortCodesSurviveIncludingCasePunctuationAndQuery() {
        for (link in listOf(
            "v.douyin.com/4FakeCodeA0/", "v.douyin.com/x-Demo_Bc9Y?share_sign=A%2Bb",
            "xhslink.com/o/9SampleCode", "xhslink.com/Abc42", "xhslink.cn/a/AbC-12_3/?$signed",
        )) checkLink("http://$link#discard", "https://$link")
    }

    @Test fun douyinDesktopAndMobileUseTheCorrespondingSharePage() {
        for (link in listOf(
            "www.douyin.com/video/$post", "m.douyin.com/share/video/$post/",
            "douyin.com/shipin/$post", "www.douyin.com/lvdetail/$post", "www.douyin.com/vsdetail/$post",
        )) checkLink("https://$link", "https://www.iesdouyin.com/share/video/$post/")
        for (link in listOf(
            "douyin.com/note/$post", "www.iesdouyin.com/share/slides/$post/",
            "m.iesdouyin.com/share/note/$post", "www.douyin.com/slides/$post",
        )) checkLink("https://$link?share_sign=a%2Fb", "https://www.iesdouyin.com/share/note/$post/?share_sign=a%2Fb")
    }

    @Test fun douyinOverlaysAndSearchPreserveTheQueryAndSelectOnlyOneWork() {
        for (link in listOf(
            "www.douyin.com/?modal_id=$post", "www.douyin.com/jingxuan?channel=music&modal_id=$post",
            "www.douyin.com/search/日落?modal_id=$post&from=web", "www.douyin.com/user/self?modal_id=$post",
            "www.douyin.com/user/abc123?vid=$post", "so.douyin.com/video/detail?aweme_id=$post",
            "www.iesdouyin.com/share/video/?item_id=$post",
        )) checkLink("https://$link", "https://www.iesdouyin.com/share/video/$post/?" + link.substringAfter('?'))
    }

    @Test fun redNoteLinksKeepTheEncodedSignatureAndSelectTheNoteInsideAProfile() {
        val discovery = "https://www.xiaohongshu.com/discovery/item/$note?$signed"
        for (link in listOf(
            "m.xiaohongshu.com/discovery/item/$note", "xiaohongshu.com/search_result/$note/",
            "www.xiaohongshu.com/user/profile/5abcdef00000000000000002/$note",
            "www.rednote.com/discovery/item/$note",
        )) checkLink("https://$link?$signed", discovery)
        checkLink("http://www.rednote.com/explore/$note?$signed#top", "https://www.xiaohongshu.com/explore/$note?$signed")
    }

    @Test fun rejectsUserPagesInvalidOrAmbiguousIdsAndUntrustedDomains() {
        for (link in listOf(
            "www.douyin.com/user/self", "www.douyin.com/jingxuan?modal_id=oops",
            "www.douyin.com/?modal_id=$post&modal_id=7100000000000000000",
            "www.douyin.com/search/?return_url=%3Fmodal_id%3D$post",
            "www.xiaohongshu.com/user/profile/$note", "www.rednote.com/explore/short",
            "www.xiaohongshu.com/search_result/$note/other", "xhslink.com/o/abc%2Ffoo",
            "other.douyin.com/video/$post", "www.rednote.com.evil.invalid/explore/$note",
            "xhslink.com:8443/o/abc", "user@v.douyin.com/abc/",
        )) assertThrows(link, IOException::class.java) { ChinaLinks.normalize("https://$link".toHttpUrl()) }
    }
}
