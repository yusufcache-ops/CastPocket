/*
 *
 *  * Copyright (C) 2024 pedroSG94.
 *  *
 *  * Licensed under the Apache License, Version 2.0 (the "License");
 *  * you may not use this file except in compliance with the License.
 *  * You may obtain a copy of the License at
 *  *
 *  * http://www.apache.org/licenses/LICENSE-2.0
 *  *
 *  * Unless required by applicable law or agreed to in writing, software
 *  * distributed under the License is distributed on an "AS IS" BASIS,
 *  * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  * See the License for the specific language governing permissions and
 *  * limitations under the License.
 *
 */

package com.castpocket.whip.webrtc

import java.lang.IllegalArgumentException

/**
 * Created by pedro on 16/7/25.
 */
object SdpParser {
  fun parseBodyAnswer(body: String): SdpInfo {
    val uFrag = extractContent(body, "a=ice-ufrag:")
    val uPass = extractContent(body, "a=ice-pwd:")
    val fingerprint = extractContent(body, "a=fingerprint:sha-256")
    val candidates = extractCandidates(body)
    val isActiveMode = extractOptionalContent(body, "a=setup:").equals("active", ignoreCase = true)
    return SdpInfo(uFrag, uPass, fingerprint, candidates, isActiveMode)
  }

  private fun extractContent(sdp: String, content: String): String {
    return sdp.lines()
      .map { it.trim() }.last { it.startsWith(content, ignoreCase = true) }.removePrefix(content).trim()
  }

  private fun extractOptionalContent(sdp: String, content: String): String? {
    return sdp.lines()
      .map { it.trim() }.lastOrNull { it.startsWith(content, ignoreCase = true) }?.substring(content.length)?.trim()
  }

  private fun extractCandidates(sdp: String): List<Candidate> {
    val prefix = "a=candidate:"
    return sdp.lines()
      .map { it.trim() }.filter { it.startsWith(prefix, ignoreCase = true) }
      .map { it.removePrefix(prefix) }.mapNotNull { candidateText ->
        // CastPocket: "typ" sonrasını anahtar/değer olarak oku; bilinmeyen alanları (ufrag, generation...) yok say.
        val values = candidateText.split(" ").filter { it.isNotEmpty() }
        if (values.size < 8 || !values[2].equals("udp", ignoreCase = true)) return@mapNotNull null
        val protocol = values[1].toIntOrNull() ?: return@mapNotNull null // 1 SRTP, 2 SRTCP
        val priority = values[3].toLongOrNull()?.toInt() ?: 0
        val address = values[4]
        val port = values[5].toIntOrNull() ?: return@mapNotNull null
        val typIndex = values.indexOf("typ")
        if (typIndex < 0 || typIndex + 1 >= values.size) return@mapNotNull null
        val type = CandidateType.entries.find { it.value == values[typIndex + 1] } ?: return@mapNotNull null
        val extra = values.drop(typIndex + 2).chunked(2).filter { it.size == 2 }.associate { it[0] to it[1] }
        val raddr = extra["raddr"]
        val rport = extra["rport"]?.toIntOrNull()
        if (raddr != null && rport != null) {
          Candidate(type, protocol, priority, raddr, rport, address, port)
        } else {
          Candidate(type, protocol, priority, address, port, null, null)
        }
      }
  }
}