package com.github.alikemalocalan.instastorysaver.model

sealed trait TimelinedMedia {
  def url: String
  def takenOn: Long
}

case class Media(url: String, takenOn: Long) extends TimelinedMedia

case class HighLightStoryMedia(url: String, takenOn: Long, title: String) extends TimelinedMedia {
  def safeTitle: String =
    Option(title).map(_.trim).filter(s => s.nonEmpty && !s.equalsIgnoreCase("null")).getOrElse("highlights")
}

case class UserStories(user: User, medias: Seq[TimelinedMedia])

case class UserFeedMedias(user: User, medias: Seq[TimelinedMedia])

case class UserHighLightStoryMedias(user: User, medias: Seq[HighLightStoryMedia])
