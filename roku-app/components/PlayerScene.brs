sub init()
    m.video = m.top.findNode("video")
    m.status = m.top.findNode("status")
    m.status.visible = true
    m.status.text = "AnimeCast Receiver listo. Esperando video..."
    m.video.observeField("state", "onVideoState")
    m.video.observeField("bufferingStatus", "onBufferingStatus")
    m.video.observeField("errorCode", "onVideoError")
    m.top.observeField("launchArgs", "onLaunchArgs")

    if m.top.launchArgs <> invalid then
        playLaunchArgs(m.top.launchArgs)
    end if
end sub

sub onLaunchArgs()
    if m.top.launchArgs <> invalid then
        playLaunchArgs(m.top.launchArgs)
    end if
end sub

sub playLaunchArgs(args as Object)
    if args = invalid then return

    mediaUrl = ""
    mediaTitle = "AnimeCast"
    streamFormat = "hls"

    if args.DoesExist("mediaUrl") then mediaUrl = args.mediaUrl
    if mediaUrl = "" and args.DoesExist("mediaurl") then mediaUrl = args.mediaurl
    if args.DoesExist("videoName") then mediaTitle = args.videoName
    if args.DoesExist("videoname") then mediaTitle = args.videoname
    if args.DoesExist("streamFormat") then streamFormat = LCase(args.streamFormat)
    if args.DoesExist("streamformat") then streamFormat = LCase(args.streamformat)
    if args.DoesExist("videoFormat") then streamFormat = LCase(args.videoFormat)

    referer = ""
    cookie = ""
    userAgent = ""
    if args.DoesExist("referer") then referer = args.referer
    if args.DoesExist("cookie") then cookie = args.cookie
    if args.DoesExist("userAgent") then userAgent = args.userAgent

    if mediaUrl = "" then
        m.status.visible = true
        m.status.text = "AnimeCast: no se recibió una dirección de video."
        return
    end if

    content = CreateObject("roSGNode", "ContentNode")
    content.url = mediaUrl
    content.title = mediaTitle
    if streamFormat = "mp4" then
        content.streamFormat = "mp4"
    else
        content.streamFormat = "hls"
    end if

    headers = []
    if referer <> "" then headers.Push("Referer: " + referer)
    if userAgent <> "" then headers.Push("User-Agent: " + userAgent)
    if cookie <> "" then headers.Push("Cookie: " + cookie)
    if headers.Count() > 0 then content.httpHeaders = headers

    m.status.visible = true
    m.status.text = "Conectando: " + mediaTitle + " (" + content.streamFormat + ")"
    m.video.content = content
    m.video.control = "play"
end sub

sub onBufferingStatus()
    info = m.video.bufferingStatus
    if info <> invalid and info.DoesExist("percentage") then
        m.status.visible = true
        m.status.text = "Cargando video: " + StrI(info.percentage) + "%"
    end if
end sub

sub onVideoError()
    if m.video.state = "error" then showVideoError()
end sub

sub showVideoError()
    code = m.video.errorCode
    message = m.video.errorMsg
    details = m.video.errorStr

    if message = invalid or message = "" then message = "Sin mensaje"
    if details = invalid or details = "" then details = "Sin detalles"

    m.status.visible = true
    m.status.text = "Error Roku " + StrI(code) + ": " + message + " · " + details
end sub

sub onVideoState()
    state = m.video.state
    if state = "playing" then
        m.status.visible = false
    else if state = "error" then
        showVideoError()
    else if state = "buffering" then
        m.status.visible = true
        m.status.text = "Preparando video..."
    else if state = "finished" then
        m.status.visible = true
        m.status.text = "Episodio terminado."
    end if
end sub

function onKeyEvent(key as String, press as Boolean) as Boolean
    if not press then return false
    if key = "back" then
        m.video.control = "stop"
        return false
    end if
    return false
end function
