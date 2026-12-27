package com.newket.client.crawling

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.springframework.stereotype.Component

@Component
class ArtistCrawlingClient {
    fun profileCrawling(query: String): List<CrawlArtistRequest> = crawling(query).profiles

    fun crawling(query: String): CrawlArtistResult {
        val document = getDocument(
            "https://search.naver.com/search.naver?where=nexearch&sm=top_hty&fbm=0&ie=utf8&ackey=8xokta1v",
            mapOf("query" to query)
        )

        return CrawlArtistResult(profiles = toProfiles(document), members = toMembers(document))
    }

    fun memberCrawling(member: CrawlGroupMember): CrawlGroupMember {
        val profile = toProfiles(getDocument(member.profileUrl)).firstOrNull() ?: return member
        val subNames = (listOf(profile.name) + profile.subName.split(","))
            .map { it.trim() }
            .filter { it.isNotBlank() && it != member.name }
            .distinct()

        return member.copy(
            subName = subNames.joinToString(", "),
            imageUrl = member.imageUrl.ifBlank { profile.imageUrl }
        )
    }

    private fun getDocument(url: String, data: Map<String, String> = emptyMap()): Document {
        val userAgent =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
                    "AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Chrome/118.0.0.0 Safari/537.36"

        return Jsoup.connect(url)
            .data(data)
            .userAgent(userAgent)
            .get()
    }

    private fun toProfiles(document: Document): List<CrawlArtistRequest> {
        val profiles = document.select(TITLE_SELECTOR).firstOrNull()
            ?.closest(".api_subject_bx, .cs_common_module, .cs_common_simple")
            ?.select(TITLE_SELECTOR)
            ?.map { toProfile(it) }
            ?: emptyList()
        val sameNameProfiles = document.select("[class*=_people_content_same_name] li._content")
            .map { toSameNameProfile(it) }

        return (profiles + sameNameProfiles).filter { it.name.isNotBlank() }
    }

    private fun toMembers(document: Document): List<CrawlGroupMember> {
        val listMembers = document.select("[class*=_memberList_] li").mapNotNull { item ->
            item.selectFirst("[class*=_infoTitle_] a")?.let { link ->
                CrawlGroupMember(
                    name = link.text(),
                    imageUrl = toOriginalSize(item.selectFirst("img")?.attr("src")),
                    profileUrl = link.absUrl("href")
                )
            }
        }

        return listMembers.ifEmpty {
            document.select("dl.info dt").firstOrNull { it.text() == "멤버" }
                ?.nextElementSibling()
                ?.select("a")
                ?.map { CrawlGroupMember(name = it.text(), imageUrl = "", profileUrl = it.absUrl("href")) }
                ?: emptyList()
        }
    }

    private fun toProfile(titleElement: Element): CrawlArtistRequest {
        val subTitles = titleElement.closest("[class*=_cmTitleArea_], .title_area")
            ?.select("[class*=_cmTopSubTitle_] [class*=_text_], div.sub_title.first_elss .txt")
            ?.eachText()
            ?: emptyList()

        val person = titleElement.closest(".api_subject_bx, .cs_common_module, .cs_common_simple .cm_inner_bx")
        val imageUrl = listOf(
            "[class*=_cmBasicInfoArea_] [class*=_thumbBox_] img",
            "a.thumb img._img",
            "ul.img_list._scroller img"
        ).firstNotNullOfOrNull { selector ->
            person?.select(selector)?.firstOrNull()?.attr("src")?.takeIf { it.isNotBlank() }
        }

        return CrawlArtistRequest(
            name = titleElement.text(),
            subName = subTitles.dropLast(1).firstOrNull() ?: "",
            nickname = subTitles.lastOrNull() ?: "",
            imageUrl = toOriginalSize(imageUrl)
        )
    }

    private fun toSameNameProfile(item: Element) = CrawlArtistRequest(
        name = item.select(".name").text(),
        subName = "",
        nickname = item.select(".sub_text").eachText().firstOrNull { !it.matches(Regex("\\d{4}")) } ?: "",
        imageUrl = toOriginalSize(item.select(".thumb img").attr("src"))
    )

    private fun toOriginalSize(imageUrl: String?) = imageUrl?.takeIf { it.startsWith("http") }
        ?.replace(Regex("type=\\w+&size=\\d+x\\d+"), "type=b&size=3000")
        ?.replace(Regex("size=\\d+"), "size=3000")
        ?: ""

    companion object {
        private const val TITLE_SELECTOR = "[class*=_cmTopTitle_] [class*=_titleText_], .area_text_title"
    }
}