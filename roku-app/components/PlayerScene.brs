sub init()
    m.video = m.top.findNode("video")
    m.status = m.top.findNode("status")
    m.status.visible = true
    m.status.text = "AnimeCast Receiver listo. Esperando video..."
    m.video.observeField("state", "onVideoState")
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
    httpReferer = ""

    if args.DoesExist("mediaUrl") then mediaUrl = args.mediaUrl
    if mediaUrl = "" and args.DoesExist("mediaurl") then mediaUrl = args.mediaurl
    if args.DoesExist("videoName") then mediaTitle = args.videoName
    if args.DoesExist("videoname") then mediaTitle = args.videoname
    if args.DoesExist("streamFormat") then streamFormat = LCase(args.streamFormat)
    if args.DoesExist("streamformat") then streamFormat = LCase(args.streamformat)
    if args.DoesExist("videoFormat") then streamFormat = LCase(args.videoFormat)
    if args.DoesExist("httpReferer") then httpReferer = args.httpReferer
    if httpReferer = "" and args.DoesExist("httpreferer") then httpReferer = args.httpreferer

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

    headers = ["User-Agent:Mozilla/5.0 (Roku; AnimeCast)"]
    if httpReferer <> "" then headers.Push("Referer:" + httpReferer)
    content.HttpHeaders = headers

    m.status.visible = true
    m.status.text = "Conectando: " + mediaTitle
    m.video.content = content
    m.video.control = "play"
end sub

sub onVideoState()
    state = m.video.state
    if state = "playing" then
        m.status.visible = false
    else if state = "error" then
        m.status.visible = true
        m.status.text = "No se pudo reproducir esta fuente. Prueba otro servidor."
    else if state = "buffering" then
        m.status.visible = true
        m.status.text = "Cargando video..."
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
