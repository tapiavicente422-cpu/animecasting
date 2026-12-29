sub Main(args as Dynamic)
    screen = CreateObject("roSGScreen")
    port = CreateObject("roMessagePort")
    screen.SetMessagePort(port)

    scene = screen.CreateScene("PlayerScene")
    if args = invalid then args = {}
    scene.launchArgs = args

    input = CreateObject("roInput")
    input.SetMessagePort(port)

    screen.Show()

    while true
        msg = wait(0, port)
        msgType = type(msg)

        if msgType = "roSGScreenEvent"
            if msg.IsScreenClosed() then return
        else if msgType = "roInputEvent"
            if msg.IsInput()
                inputArgs = msg.GetInfo()
                if inputArgs <> invalid then
                    scene.launchArgs = inputArgs
                end if
            end if
        end if
    end while
end sub
