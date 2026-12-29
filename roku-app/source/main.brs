sub Main()
    screen = CreateObject("roSGScreen")
    port = CreateObject("roMessagePort")
    screen.setMessagePort(port)

    scene = screen.CreateScene("PlayerScene")
    appInfo = CreateObject("roAppInfo")
    args = appInfo.GetInfo("args")
    scene.launchArgs = args

    screen.show()
    while true
        msg = wait(0, port)
        if msg = invalid then
            ' Keep the player scene active until Roku closes the channel.
        end if
    end while
end sub
